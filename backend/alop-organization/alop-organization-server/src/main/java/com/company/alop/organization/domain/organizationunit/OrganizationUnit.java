package com.company.alop.organization.domain.organizationunit;

import com.company.alop.organization.api.enums.OrganizationStatus;
import com.company.alop.organization.api.enums.OrganizationUnitType;
import com.company.alop.organization.domain.model.OrganizationDomainException;
import com.company.alop.organization.domain.model.OrganizationErrorCode;
import java.util.Objects;

/**
 * Aggregate root representing a node in a tenant's organization hierarchy.
 */
public final class OrganizationUnit {

  private final long id;
  private final long tenantId;
  private Long parentId;
  private String orgCode;
  private String orgName;
  private OrganizationUnitType orgType;
  private String path;
  private int levelNo;
  private OrganizationStatus status;

  public OrganizationUnit(
      long id,
      long tenantId,
      Long parentId,
      String orgCode,
      String orgName,
      OrganizationUnitType orgType,
      String path,
      int levelNo,
      OrganizationStatus status) {
    if (id <= 0) {
      throw new OrganizationDomainException(OrganizationErrorCode.ORG_INVALID_INPUT, "id must be positive");
    }
    if (tenantId <= 0) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN, "tenantId must be positive");
    }
    if (orgCode == null || orgCode.isBlank()) {
      throw new OrganizationDomainException(OrganizationErrorCode.ORG_INVALID_INPUT, "orgCode must not be blank");
    }
    if (orgName == null || orgName.isBlank()) {
      throw new OrganizationDomainException(OrganizationErrorCode.ORG_INVALID_INPUT, "orgName must not be blank");
    }
    if (path == null || path.isBlank() || !path.startsWith("/")) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_INVALID_INPUT, "path must start with '/'");
    }
    if (levelNo < 1) {
      throw new OrganizationDomainException(OrganizationErrorCode.ORG_INVALID_INPUT, "levelNo must be >= 1");
    }
    if (parentId != null && parentId.longValue() == id) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CYCLE_DETECTED, "Organization unit cannot be its own parent");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.parentId = parentId;
    this.orgCode = orgCode.trim();
    this.orgName = orgName.trim();
    this.orgType = orgType == null ? OrganizationUnitType.DEPARTMENT : orgType;
    this.path = path;
    this.levelNo = levelNo;
    this.status = status == null ? OrganizationStatus.ACTIVE : status;
  }

  public static OrganizationUnit createRoot(
      long id, long tenantId, String orgCode, String orgName, OrganizationUnitType orgType) {
    return new OrganizationUnit(
        id, tenantId, null, orgCode, orgName, orgType, "/" + id, 1, OrganizationStatus.ACTIVE);
  }

  public static OrganizationUnit createChild(
      long id, OrganizationUnit parent, String orgCode, String orgName, OrganizationUnitType orgType) {
    Objects.requireNonNull(parent, "parent must not be null");
    if (parent.status() == OrganizationStatus.ARCHIVED) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_STATUS_INVALID_TRANSITION,
          "Cannot attach child organization under an archived parent");
    }
    return new OrganizationUnit(
        id,
        parent.tenantId(),
        parent.id(),
        orgCode,
        orgName,
        orgType,
        parent.path() + "/" + id,
        parent.levelNo() + 1,
        OrganizationStatus.ACTIVE);
  }

  /**
   * Moves this unit under a new parent (or to root when {@code newParent == null}).
   * Prevents self-parenting, moving under a descendant (cycle), and cross-tenant moves.
   */
  public void moveToParent(OrganizationUnit newParent) {
    if (this.status == OrganizationStatus.ARCHIVED) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_STATUS_INVALID_TRANSITION,
          "Archived organization unit cannot be moved");
    }
    if (newParent == null) {
      this.parentId = null;
      this.path = "/" + this.id;
      this.levelNo = 1;
      return;
    }
    if (newParent.tenantId != this.tenantId) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CROSS_TENANT_FORBIDDEN,
          "Cannot move organization unit across tenants");
    }
    if (newParent.id == this.id || newParent.isDescendantOf(this.path)) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_CYCLE_DETECTED,
          "Moving organization unit under itself or its descendant creates a cycle");
    }
    this.parentId = newParent.id;
    this.path = newParent.path + "/" + this.id;
    this.levelNo = newParent.levelNo + 1;
  }

  /**
   * Rebases this unit's materialized path and level after an ancestor moved.
   */
  public void rebasePath(String oldAncestorPath, String newAncestorPath, int levelDelta) {
    if (!isDescendantOf(oldAncestorPath)) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_INVALID_INPUT,
          "Unit is not a descendant of the supplied ancestor path");
    }
    this.path = newAncestorPath + this.path.substring(oldAncestorPath.length());
    this.levelNo = this.levelNo + levelDelta;
  }

  public boolean isDescendantOf(String ancestorPath) {
    if (ancestorPath == null || ancestorPath.isBlank()) {
      return false;
    }
    String prefix = ancestorPath.endsWith("/") ? ancestorPath : ancestorPath + "/";
    return this.path.startsWith(prefix);
  }

  public boolean isActive() {
    return this.status == OrganizationStatus.ACTIVE;
  }

  public void rename(String newName) {
    if (newName == null || newName.isBlank()) {
      throw new OrganizationDomainException(OrganizationErrorCode.ORG_INVALID_INPUT, "orgName must not be blank");
    }
    this.orgName = newName.trim();
  }

  public void deactivate() {
    if (this.status != OrganizationStatus.ACTIVE) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_STATUS_INVALID_TRANSITION,
          "Only ACTIVE organization unit can be deactivated");
    }
    this.status = OrganizationStatus.INACTIVE;
  }

  public void activate() {
    if (this.status != OrganizationStatus.INACTIVE) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_STATUS_INVALID_TRANSITION,
          "Only INACTIVE organization unit can be activated");
    }
    this.status = OrganizationStatus.ACTIVE;
  }

  public void archive() {
    if (this.status == OrganizationStatus.ARCHIVED) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_STATUS_INVALID_TRANSITION,
          "Organization unit is already archived");
    }
    this.status = OrganizationStatus.ARCHIVED;
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public Long parentId() { return parentId; }
  public String orgCode() { return orgCode; }
  public String orgName() { return orgName; }
  public OrganizationUnitType orgType() { return orgType; }
  public String path() { return path; }
  public int levelNo() { return levelNo; }
  public OrganizationStatus status() { return status; }
}
