package cc.ivera.alop.search.api.client;

import cc.ivera.alop.search.api.dto.ReindexJobDto;
import cc.ivera.alop.search.api.dto.SearchDocumentDto;
import cc.ivera.alop.search.api.dto.SearchQueryRequest;
import java.util.List;

/**
 * Published RPC/client contract for querying and rebuilding tenant-isolated search projections.
 */
public interface SearchQueryClient {

  List<SearchDocumentDto> search(SearchQueryRequest request);

  ReindexJobDto triggerReindex(long tenantId, String docType, long targetGeneration);
}
