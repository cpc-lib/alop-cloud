package com.company.alop.framework.audit;

import java.sql.Timestamp;

/** Row entity mapped from the {@code audit_log} table for archive export. */
public class AuditLogArchiveRow {

  private Long id;
  private Long tenantId;
  private Long operatorId;
  private Long supportSessionId;
  private String businessType;
  private Long businessId;
  private String action;
  private String beforeSnapshot;
  private String afterSnapshot;
  private String reason;
  private String ip;
  private String device;
  private String traceId;
  private Timestamp createdAt;

  public Long getId() {
    return id;
  }

  public void setId(Long id) {
    this.id = id;
  }

  public Long getTenantId() {
    return tenantId;
  }

  public void setTenantId(Long tenantId) {
    this.tenantId = tenantId;
  }

  public Long getOperatorId() {
    return operatorId;
  }

  public void setOperatorId(Long operatorId) {
    this.operatorId = operatorId;
  }

  public Long getSupportSessionId() {
    return supportSessionId;
  }

  public void setSupportSessionId(Long supportSessionId) {
    this.supportSessionId = supportSessionId;
  }

  public String getBusinessType() {
    return businessType;
  }

  public void setBusinessType(String businessType) {
    this.businessType = businessType;
  }

  public Long getBusinessId() {
    return businessId;
  }

  public void setBusinessId(Long businessId) {
    this.businessId = businessId;
  }

  public String getAction() {
    return action;
  }

  public void setAction(String action) {
    this.action = action;
  }

  public String getBeforeSnapshot() {
    return beforeSnapshot;
  }

  public void setBeforeSnapshot(String beforeSnapshot) {
    this.beforeSnapshot = beforeSnapshot;
  }

  public String getAfterSnapshot() {
    return afterSnapshot;
  }

  public void setAfterSnapshot(String afterSnapshot) {
    this.afterSnapshot = afterSnapshot;
  }

  public String getReason() {
    return reason;
  }

  public void setReason(String reason) {
    this.reason = reason;
  }

  public String getIp() {
    return ip;
  }

  public void setIp(String ip) {
    this.ip = ip;
  }

  public String getDevice() {
    return device;
  }

  public void setDevice(String device) {
    this.device = device;
  }

  public String getTraceId() {
    return traceId;
  }

  public void setTraceId(String traceId) {
    this.traceId = traceId;
  }

  public Timestamp getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(Timestamp createdAt) {
    this.createdAt = createdAt;
  }
}
