package com.company.alop.search.api.client;

import com.company.alop.search.api.dto.ReindexJobDto;
import com.company.alop.search.api.dto.SearchDocumentDto;
import com.company.alop.search.api.dto.SearchQueryRequest;
import java.util.List;

/**
 * Published RPC/client contract for querying and rebuilding tenant-isolated search projections.
 */
public interface SearchQueryClient {

  List<SearchDocumentDto> search(SearchQueryRequest request);

  ReindexJobDto triggerReindex(long tenantId, String docType, long targetGeneration);
}
