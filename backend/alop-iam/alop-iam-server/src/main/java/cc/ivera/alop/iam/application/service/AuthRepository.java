package cc.ivera.alop.iam.application.service;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public interface AuthRepository {

  record UserRecord(long userId, String username, String passwordHash, String status) {
  }

  record MembershipRecord(
      long membershipId, long tenantId, long userId, String displayName, String status, Long primaryOrgId) {
    public MembershipRecord(long membershipId, long tenantId, long userId, String displayName, String status) {
      this(membershipId, tenantId, userId, displayName, status, null);
    }
  }

  record RoleSummary(long roleId, String roleCode, String roleName, String status) {
  }

  Optional<UserRecord> findUserByUsername(String username) throws SQLException;

  Optional<UserRecord> findUserById(long userId) throws SQLException;

  List<MembershipRecord> findActiveMembershipsByUserId(long userId) throws SQLException;

  List<RoleSummary> findActiveRolesByMembership(long tenantId, long membershipId) throws SQLException;

  List<String> findEffectivePermissions(long tenantId, long membershipId) throws SQLException;
}
