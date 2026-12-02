package dev.markellos.reconciliation;

import static org.springframework.http.HttpStatus.*;

import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.*;
import org.apache.commons.csv.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class ReconciliationService {
  public enum Source {
    INTERNAL,
    PROVIDER
  }

  public record Batch(String id, String source, int rowCount) {}

  public record Run(String id, String internalBatchId, String providerBatchId) {}

  record Row(String accountId, String reference, String currency, BigDecimal amount, int number) {}

  record Key(String accountId, String reference, String currency) {}

  record Aggregate(int count, BigDecimal amount) {}

  private final JdbcTemplate db;

  public ReconciliationService(JdbcTemplate db) {
    this.db = db;
  }

  private static ResponseStatusException bad(String detail) {
    return new ResponseStatusException(BAD_REQUEST, detail);
  }

  @Transactional
  public Batch importCsv(Source source, String requestKey, byte[] bytes) {
    if (requestKey == null || !requestKey.matches("[A-Za-z0-9._-]{1,100}"))
      throw bad("Idempotency-Key must be 1-100 letters, digits, dots, underscores or hyphens");
    if (bytes.length == 0 || bytes.length > 2_000_000)
      throw bad("CSV must be between 1 byte and 2 MB");
    String hash;
    try {
      hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
    var existing = db.queryForList("SELECT * FROM import_batch WHERE request_key=?", requestKey);
    if (!existing.isEmpty()) {
      var b = existing.getFirst();
      if (!hash.equals(b.get("content_hash")) || !source.name().equals(b.get("source")))
        throw new ResponseStatusException(
            CONFLICT, "Idempotency key already used for different content or source");
      return new Batch(
          (String) b.get("id"), (String) b.get("source"), ((Number) b.get("row_count")).intValue());
    }
    var accounts = new HashMap<String, String>();
    db.query(
        "SELECT id,code FROM account",
        r -> {
          accounts.put(r.getString("code"), r.getString("id"));
        });
    var currencies = new HashSet<>(db.queryForList("SELECT code FROM currency", String.class));
    var rows = new ArrayList<Row>();
    try (var parser =
        CSVFormat.DEFAULT
            .builder()
            .setHeader()
            .setSkipHeaderRecord(true)
            .setTrim(true)
            .get()
            .parse(
                new InputStreamReader(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8))) {
      if (!parser.getHeaderNames().equals(List.of("account", "reference", "currency", "amount")))
        throw bad("Expected headers: account,reference,currency,amount");
      for (CSVRecord record : parser) {
        int line = (int) record.getRecordNumber() + 1;
        if (rows.size() >= 10000) throw bad("Maximum 10000 rows per import");
        if (record.size() != 4) throw bad("Wrong number of fields at row " + line);
        String account = accounts.get(record.get("account"));
        String reference = record.get("reference");
        String currency = record.get("currency");
        if (account == null) throw bad("Unknown account at row " + line);
        if (reference.isBlank() || reference.length() > 100)
          throw bad("Invalid reference at row " + line);
        if (!currencies.contains(currency)) throw bad("Unsupported currency at row " + line);
        if (!record.get("amount").matches("-?[0-9]{1,16}([.][0-9]{1,2})?"))
          throw bad("Amount must be a plain decimal with at most 2 decimal places at row " + line);
        var amount = new BigDecimal(record.get("amount")).setScale(2);
        rows.add(new Row(account, reference, currency, amount, line));
      }
    } catch (IOException | UncheckedIOException | IllegalArgumentException e) {
      throw bad("Malformed CSV");
    }
    if (rows.isEmpty()) throw bad("CSV must contain at least one transaction");
    String batchId = UUID.randomUUID().toString();
    db.update(
        "INSERT INTO import_batch(id,source,request_key,content_hash,row_count,created_at) VALUES"
            + " (?,?,?,?,?,?)",
        batchId,
        source.name(),
        requestKey,
        hash,
        rows.size(),
        OffsetDateTime.now());
    db.batchUpdate(
        "INSERT INTO"
            + " ledger_transaction(id,batch_id,account_id,reference,currency_code,amount,row_number)"
            + " VALUES (?,?,?,?,?,?,?)",
        rows,
        500,
        (statement, row) -> {
          statement.setString(1, UUID.randomUUID().toString());
          statement.setString(2, batchId);
          statement.setString(3, row.accountId());
          statement.setString(4, row.reference());
          statement.setString(5, row.currency());
          statement.setBigDecimal(6, row.amount());
          statement.setInt(7, row.number());
        });
    return new Batch(batchId, source.name(), rows.size());
  }

  private Map<Key, Aggregate> aggregate(String batchId) {
    var result = new LinkedHashMap<Key, Aggregate>();
    db.query(
        "SELECT account_id,reference,currency_code,COUNT(*) AS n,SUM(amount) AS total FROM"
            + " ledger_transaction WHERE batch_id=? GROUP BY account_id,reference,currency_code"
            + " ORDER BY account_id,reference,currency_code",
        r -> {
          result.put(
              new Key(
                  r.getString("account_id"),
                  r.getString("reference"),
                  r.getString("currency_code")),
              new Aggregate(r.getInt("n"), r.getBigDecimal("total")));
        },
        batchId);
    return result;
  }

  @Transactional
  public Run reconcile(String internalId, String providerId) {
    // The internal batch lock also serializes retries of the same pair.
    var internal =
        db.queryForList("SELECT source FROM import_batch WHERE id=? FOR UPDATE", internalId);
    var provider = db.queryForList("SELECT source FROM import_batch WHERE id=?", providerId);
    if (internal.isEmpty() || provider.isEmpty())
      throw new ResponseStatusException(NOT_FOUND, "Batch not found");
    if (!internal.getFirst().get("source").equals("INTERNAL")
        || !provider.getFirst().get("source").equals("PROVIDER"))
      throw bad("Choose INTERNAL then PROVIDER batches");
    var old =
        db.queryForList(
            "SELECT id FROM reconciliation_run WHERE internal_batch_id=? AND provider_batch_id=?",
            internalId,
            providerId);
    if (!old.isEmpty()) return new Run((String) old.getFirst().get("id"), internalId, providerId);
    String runId = UUID.randomUUID().toString();
    db.update(
        "INSERT INTO reconciliation_run(id,internal_batch_id,provider_batch_id,created_at) VALUES"
            + " (?,?,?,?)",
        runId,
        internalId,
        providerId,
        OffsetDateTime.now());
    var left = aggregate(internalId);
    var right = aggregate(providerId);
    var keys = new LinkedHashSet<>(left.keySet());
    keys.addAll(right.keySet());
    for (var key : keys) {
      var a = left.get(key);
      var b = right.get(key);
      String status;
      if ((a != null && a.count() > 1) || (b != null && b.count() > 1)) status = "DUPLICATE";
      else if (a == null) status = "MISSING_INTERNAL";
      else if (b == null) status = "MISSING_PROVIDER";
      else if (a.amount().compareTo(b.amount()) != 0) status = "AMOUNT_MISMATCH";
      else status = "MATCHED";
      db.update(
          "INSERT INTO"
              + " reconciliation_result(id,run_id,account_id,reference,currency_code,status,internal_count,provider_count,internal_amount,provider_amount)"
              + " VALUES (?,?,?,?,?,?,?,?,?,?)",
          UUID.randomUUID().toString(),
          runId,
          key.accountId(),
          key.reference(),
          key.currency(),
          status,
          a == null ? 0 : a.count(),
          b == null ? 0 : b.count(),
          a == null ? null : a.amount(),
          b == null ? null : b.amount());
    }
    return new Run(runId, internalId, providerId);
  }

  public List<Map<String, Object>> results(String id, String status, int limit, int offset) {
    if (db.queryForObject("SELECT COUNT(*) FROM reconciliation_run WHERE id=?", Integer.class, id)
        == 0) throw new ResponseStatusException(NOT_FOUND, "Run not found");
    String select =
        "SELECT r.id,r.reference,a.code AS"
            + " account,r.currency_code,r.status,r.internal_count,r.provider_count,r.internal_amount,r.provider_amount"
            + " FROM reconciliation_result r JOIN account a ON a.id=r.account_id WHERE r.run_id=?";
    if (status == null)
      return normalize(
          db.queryForList(
              select + " ORDER BY r.reference,r.id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
              id,
              offset,
              limit));
    if (!Set.of("MATCHED", "DUPLICATE", "AMOUNT_MISMATCH", "MISSING_INTERNAL", "MISSING_PROVIDER")
        .contains(status)) throw bad("Invalid status");
    return normalize(
        db.queryForList(
            select
                + " AND r.status=? ORDER BY r.reference,r.id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
            id,
            status,
            offset,
            limit));
  }

  private List<Map<String, Object>> normalize(List<Map<String, Object>> rows) {
    return rows.stream()
        .map(
            row -> {
              Map<String, Object> normalized = new LinkedHashMap<>();
              row.forEach((key, value) -> normalized.put(key.toLowerCase(Locale.ROOT), value));
              return normalized;
            })
        .toList();
  }
}
