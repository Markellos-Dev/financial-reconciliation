package dev.markellos.reconciliation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import java.io.IOException;
import java.util.*;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
@Validated
class ReconciliationController {
  record CreateRun(@NotBlank String internalBatchId, @NotBlank String providerBatchId) {}

  private final ReconciliationService service;

  ReconciliationController(ReconciliationService service) {
    this.service = service;
  }

  @PostMapping(value = "/imports/{source}", consumes = "multipart/form-data")
  ReconciliationService.Batch upload(
      @PathVariable ReconciliationService.Source source,
      @RequestHeader("Idempotency-Key") String key,
      @RequestPart("file") MultipartFile file)
      throws IOException {
    return service.importCsv(source, key, file.getBytes());
  }

  @PostMapping("/reconciliations")
  ReconciliationService.Run run(@Valid @RequestBody CreateRun body) {
    return service.reconcile(body.internalBatchId(), body.providerBatchId());
  }

  @GetMapping("/reconciliations/{id}/results")
  List<Map<String, Object>> results(
      @PathVariable String id,
      @RequestParam(required = false) String status,
      @RequestParam(defaultValue = "20") @Min(1) @Max(100) int limit,
      @RequestParam(defaultValue = "0") @Min(0) int offset) {
    return service.results(id, status, limit, offset);
  }
}
