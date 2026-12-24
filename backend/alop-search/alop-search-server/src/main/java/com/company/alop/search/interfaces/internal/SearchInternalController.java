package com.company.alop.search.interfaces.internal;

import com.company.alop.search.api.dto.SearchDocumentDto;
import com.company.alop.search.application.assembler.SearchDocumentAssembler;
import com.company.alop.search.application.query.SearchDocumentsQuery;
import com.company.alop.search.application.query.SearchDocumentsQueryHandler;
import com.company.alop.search.domain.repository.SearchDocumentRepository;
import com.company.alop.search.domain.repository.SearchDocumentRepository.SearchIndexDocument;
import java.util.List;
import java.util.Objects;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Internal mTLS REST endpoint for cross-service tenant-isolated search projection queries
 * and versioned document indexing.
 */
@RestController
@RequestMapping("/internal/v1/search")
public class SearchInternalController {

  private final SearchDocumentRepository repository;
  private final SearchDocumentsQueryHandler queryHandler;

  public SearchInternalController(SearchDocumentRepository repository) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
    this.queryHandler = new SearchDocumentsQueryHandler(repository);
  }

  @GetMapping("/documents")
  public ResponseEntity<List<SearchDocumentDto>> searchDocuments(
      @RequestParam("tenantId") long tenantId,
      @RequestParam(value = "docType", required = false) String docType,
      @RequestParam(value = "q", required = false) String q,
      @RequestParam(value = "status", required = false) String status,
      @RequestParam(value = "limit", defaultValue = "200") int limit) {
    List<SearchDocumentDto> results = queryHandler.handle(
        new SearchDocumentsQuery(tenantId, docType, q, status, limit));
    return ResponseEntity.ok(results);
  }

  @PostMapping("/documents")
  public ResponseEntity<SearchDocumentDto> upsertDocument(
      @RequestBody SearchDocumentDto dto,
      @RequestParam(value = "requireNewerVersion", defaultValue = "true") boolean requireNewerVersion) {
    Objects.requireNonNull(dto, "dto must not be null");
    SearchIndexDocument indexDoc = new SearchIndexDocument(
        dto.tenantId(),
        dto.docType(),
        dto.docId(),
        dto.title(),
        dto.keywords(),
        dto.status(),
        dto.sourceEventId(),
        dto.sourceVersion());
    repository.upsert(indexDoc, requireNewerVersion);
    return ResponseEntity.ok(SearchDocumentAssembler.toDto(indexDoc));
  }
}
