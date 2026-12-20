package com.company.alop.search.infrastructure.persistence.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.company.alop.search.infrastructure.persistence.entity.SearchDocumentEntity;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus mapper backed by {@code mapper/SearchDocumentMapper.xml}. */
public interface SearchDocumentMapper extends BaseMapper<SearchDocumentEntity> {

  int insertDocument(SearchDocumentEntity entity);

  int updateByNaturalKey(
      @Param("tenantId") long tenantId,
      @Param("docType") String docType,
      @Param("docId") long docId,
      @Param("title") String title,
      @Param("keywords") String keywords,
      @Param("status") String status,
      @Param("sourceEventId") String sourceEventId,
      @Param("sourceVersion") long sourceVersion,
      @Param("updatedAt") LocalDateTime updatedAt,
      @Param("requireNewerVersion") boolean requireNewerVersion);

  Integer existsByNaturalKey(
      @Param("tenantId") long tenantId,
      @Param("docType") String docType,
      @Param("docId") long docId);

  List<SearchDocumentEntity> searchDocuments(
      @Param("tenantId") long tenantId,
      @Param("docType") String docType,
      @Param("likePattern") String likePattern,
      @Param("limit") int limit);
}
