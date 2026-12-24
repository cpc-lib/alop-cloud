package com.company.alop.iam.application.query;

/** Query for paginated listing of tenant users under explicit tenant scope. */
public record ListTenantUsersQuery(
    long tenantId,
    String keyword,
    String status,
    int pageNo,
    int pageSize) {

  public ListTenantUsersQuery {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    pageNo = Math.max(1, pageNo);
    pageSize = Math.min(200, Math.max(1, pageSize));
  }

  public int offset() {
    return (pageNo - 1) * pageSize;
  }
}
