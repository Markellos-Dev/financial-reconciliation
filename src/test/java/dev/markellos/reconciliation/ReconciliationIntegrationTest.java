package dev.markellos.reconciliation;

import static dev.markellos.reconciliation.ReconciliationService.Source.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest
@AutoConfigureMockMvc
class ReconciliationIntegrationTest {
  @Autowired ReconciliationService service;
  @Autowired JdbcTemplate db;
  @Autowired MockMvc api;

  byte[] csv(String rows) {
    return ("account,reference,currency,amount\n" + rows).getBytes(StandardCharsets.UTF_8);
  }

  String key() {
    return UUID.randomUUID().toString();
  }

  @Test
  void classifiesAllOutcomesWithoutFloatingPointErrors() {
    var a =
        service.importCsv(
            INTERNAL,
            key(),
            csv(
                "DEMO-001,match,EUR,0.30\n"
                    + "DEMO-001,mismatch,EUR,10.00\n"
                    + "DEMO-001,missing,EUR,3.00\n"
                    + "DEMO-001,duplicate,EUR,1.00\n"
                    + "DEMO-001,duplicate,EUR,1.00\n"));
    var b =
        service.importCsv(
            PROVIDER,
            key(),
            csv(
                "DEMO-001,match,EUR,0.30\n"
                    + "DEMO-001,mismatch,EUR,9.99\n"
                    + "DEMO-001,extra,EUR,4.00\n"
                    + "DEMO-001,duplicate,EUR,2.00\n"));
    var run = service.reconcile(a.id(), b.id());
    assertThat(service.reconcile(a.id(), b.id()).id()).isEqualTo(run.id());
    var results = service.results(run.id(), null, 100, 0);
    assertThat(results).hasSize(5);
    assertThat(results.stream().map(r -> r.get("status")))
        .containsExactlyInAnyOrder(
            "MATCHED", "AMOUNT_MISMATCH", "MISSING_PROVIDER", "MISSING_INTERNAL", "DUPLICATE");
    assertThat(service.results(run.id(), "DUPLICATE", 20, 0)).hasSize(1);
  }

  @Test
  void importRetriesDoNotDuplicateTransactions() {
    String key = key();
    var bytes = csv("DEMO-001,x,EUR,12.34\n");
    var first = service.importCsv(INTERNAL, key, bytes);
    assertThat(service.importCsv(INTERNAL, key, bytes).id()).isEqualTo(first.id());
    assertThatThrownBy(() -> service.importCsv(PROVIDER, key, bytes))
        .isInstanceOf(ResponseStatusException.class);
    assertThatThrownBy(() -> service.importCsv(INTERNAL, key, csv("DEMO-001,x,EUR,12.35\n")))
        .isInstanceOf(ResponseStatusException.class);
  }

  @Test
  void invalidRowsLeaveNoPartialImport() {
    int before = db.queryForObject("SELECT COUNT(*) FROM import_batch", Integer.class);
    assertThatThrownBy(
            () ->
                service.importCsv(
                    INTERNAL, key(), csv("DEMO-001,valid,EUR,10\nDEMO-001,bad,EUR,1.234\n")))
        .isInstanceOf(ResponseStatusException.class);
    assertThat(db.queryForObject("SELECT COUNT(*) FROM import_batch", Integer.class))
        .isEqualTo(before);
  }

  @Test
  void quotedCsvAndCurrencySeparation() {
    var a =
        service.importCsv(
            INTERNAL, key(), csv("DEMO-001,\"ref,comma\",EUR,12.34\nDEMO-001,same,USD,10\n"));
    var b =
        service.importCsv(
            PROVIDER, key(), csv("DEMO-001,\"ref,comma\",EUR,12.34\nDEMO-001,same,EUR,10\n"));
    var run = service.reconcile(a.id(), b.id());
    assertThat(service.results(run.id(), null, 100, 0)).hasSize(3);
  }

  @Test
  void rejectsBadHeadersUnknownAccountsAndReversedSources() {
    assertThatThrownBy(() -> service.importCsv(INTERNAL, key(), "bad,headers".getBytes()))
        .isInstanceOf(ResponseStatusException.class);
    assertThatThrownBy(() -> service.importCsv(INTERNAL, key(), csv("UNKNOWN,x,EUR,1\n")))
        .isInstanceOf(ResponseStatusException.class);
    var a = service.importCsv(INTERNAL, key(), csv("DEMO-001,x,EUR,1\n"));
    assertThatThrownBy(() -> service.reconcile(a.id(), a.id()))
        .isInstanceOf(ResponseStatusException.class);
  }

  @Test
  void protectsImportsAndValidatesRequests() throws Exception {
    api.perform(post("/api/reconciliations")).andExpect(status().isUnauthorized());
    api.perform(
            post("/api/reconciliations")
                .with(httpBasic("member", "test-member-password"))
                .contentType("application/json")
                .content("{}"))
        .andExpect(status().isForbidden());
    api.perform(
            post("/api/reconciliations")
                .with(httpBasic("admin", "test-admin-password"))
                .contentType("application/json")
                .content("{}"))
        .andExpect(status().isBadRequest());
  }
}
