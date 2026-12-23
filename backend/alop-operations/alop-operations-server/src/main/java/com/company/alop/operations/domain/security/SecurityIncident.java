package com.company.alop.operations.domain.security;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.api.enums.SecurityIncidentStatus;
import com.company.alop.operations.domain.model.OperationsErrors;
import java.time.Instant;
import java.util.Objects;

/** Security incident aggregate for property security operations. */
public class SecurityIncident {

  public long id;
  public long tenantId;
  public String incidentNo;
  public long resourceUnitId;
  public String severity;
  public SecurityIncidentStatus status;
  public String description;
  public String resolution;
  public int version;
  public Instant reportedAt;

  public static SecurityIncident report(
      long id, long tenantId, String incidentNo, long resourceUnitId,
      String severity, String description, Instant now) {
    if (id <= 0 || tenantId <= 0 || resourceUnitId <= 0) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    if (incidentNo == null || incidentNo.isBlank()
        || severity == null || severity.isBlank()
        || description == null || description.isBlank()) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    Objects.requireNonNull(now, "now must not be null");
    SecurityIncident incident = new SecurityIncident();
    incident.id = id;
    incident.tenantId = tenantId;
    incident.incidentNo = incidentNo.trim();
    incident.resourceUnitId = resourceUnitId;
    incident.severity = severity.trim().toUpperCase();
    incident.status = SecurityIncidentStatus.REPORTED;
    incident.description = description;
    incident.version = 0;
    incident.reportedAt = now;
    return incident;
  }

  public void acknowledge() {
    if (status != SecurityIncidentStatus.REPORTED) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = SecurityIncidentStatus.ACKNOWLEDGED;
    this.version++;
  }

  public void resolve(String resolution) {
    if (status != SecurityIncidentStatus.ACKNOWLEDGED) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    if (resolution == null || resolution.isBlank()) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    this.resolution = resolution.trim();
    this.status = SecurityIncidentStatus.RESOLVED;
    this.version++;
  }

  public void close() {
    if (status != SecurityIncidentStatus.RESOLVED) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = SecurityIncidentStatus.CLOSED;
    this.version++;
  }
}
