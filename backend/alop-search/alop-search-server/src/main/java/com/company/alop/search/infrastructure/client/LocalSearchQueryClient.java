package com.company.alop.search.infrastructure.client;

import com.company.alop.search.api.client.SearchQueryClient;
import com.company.alop.search.api.dto.ReindexJobDto;
import com.company.alop.search.api.dto.SearchDocumentDto;
import com.company.alop.search.api.dto.SearchQueryRequest;
import com.company.alop.search.application.command.StartReindexCommand;
import com.company.alop.search.application.query.SearchDocumentsQuery;
import com.company.alop.search.application.query.SearchDocumentsQueryHandler;
import com.company.alop.search.application.saga.TenantReindexSaga;
import java.util.List;
import java.util.Objects;

/**
 * In-process {@link SearchQueryClient} adapter delegating to application query handler and reindex saga.
 */
public class LocalSearchQueryClient implements SearchQueryClient {

  private final SearchDocumentsQueryHandler queryHandler;
  private final TenantReindexSaga reindexSaga;

  public LocalSearchQueryClient(
      SearchDocumentsQueryHandler queryHandler,
      TenantReindexSaga reindexSaga) {
    this.queryHandler = Objects.requireNonNull(queryHandler, "queryHandler must not be null");
    this.reindexSaga = Objects.requireNonNull(reindexSaga, "reindexSaga must not be null");
  }

  @Override
  public List<SearchDocumentDto> search(SearchQueryRequest request) {
    Objects.requireNonNull(request, "request must not be null");
    int fetchLimit = Math.min((request.page() + 1) * request.size(), SearchQueryRequest.MAX_PAGE_SIZE);
    List<SearchDocumentDto> all = queryHandler.handle(new SearchDocumentsQuery(
        request.tenantId(), request.docType(), request.query(), request.status(), fetchLimit));
    int fromIndex = request.page() * request.size();
    if (fromIndex >= all.size()) {
      return List.of();
    }
    int toIndex = Math.min(fromIndex + request.size(), all.size());
    return all.subList(fromIndex, toIndex);
  }

  @Override
  public ReindexJobDto triggerReindex(long tenantId, String docType, long targetGeneration) {
    return reindexSaga.execute(new StartReindexCommand(tenantId, docType, targetGeneration, "internal-client"));
  }
}
