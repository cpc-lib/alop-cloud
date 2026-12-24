package com.company.alop.search.application.query;

import com.company.alop.search.api.dto.SearchDocumentDto;
import com.company.alop.search.application.assembler.SearchDocumentAssembler;
import com.company.alop.search.domain.model.VersionedSearchDocument;
import com.company.alop.search.domain.repository.SearchDocumentRepository;
import com.company.alop.search.domain.specification.SearchFilterSpecification;
import java.util.List;
import java.util.Objects;

/**
 * Query handler enforcing strict tenant isolation and domain filter specifications.
 */
public class SearchDocumentsQueryHandler {

  private final SearchDocumentRepository repository;

  public SearchDocumentsQueryHandler(SearchDocumentRepository repository) {
    this.repository = Objects.requireNonNull(repository, "repository must not be null");
  }

  public List<SearchDocumentDto> handle(SearchDocumentsQuery query) {
    Objects.requireNonNull(query, "query must not be null");
    SearchFilterSpecification spec = new SearchFilterSpecification(
        query.tenantId(), query.docType(), query.query(), query.status(), null, query.limit());
    return repository.search(spec.tenantId(), spec.docType(), spec.query(), spec.limit()).stream()
        .map(SearchDocumentAssembler::toDomain)
        .filter(spec::matches)
        .map(SearchDocumentAssembler::toDto)
        .toList();
  }

  public List<VersionedSearchDocument> handleDomain(SearchFilterSpecification spec) {
    Objects.requireNonNull(spec, "spec must not be null");
    return repository.search(spec.tenantId(), spec.docType(), spec.query(), spec.limit()).stream()
        .map(SearchDocumentAssembler::toDomain)
        .filter(spec::matches)
        .toList();
  }
}
