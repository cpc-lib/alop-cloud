package com.company.alop.framework.audit;

import java.sql.Timestamp;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for the shared {@code audit_log} table. */
public interface AuditMapper {

  int insertAuditLog(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("operatorId") Long operatorId,
      @Param("supportSessionId") Long supportSessionId,
      @Param("businessType") String businessType,
      @Param("businessId") long businessId,
      @Param("action") String action,
      @Param("beforeSnapshot") String beforeSnapshot,
      @Param("afterSnapshot") String afterSnapshot,
      @Param("reason") String reason,
      @Param("ip") String ip,
      @Param("device") String device,
      @Param("traceId") String traceId,
      @Param("createdAt") Timestamp createdAt);

  List<AuditLogArchiveRow> selectArchiveBatch(
      @Param("tenantId") Long tenantId,
      @Param("archiveCutoff") Timestamp archiveCutoff,
      @Param("limit") int limit);
}
