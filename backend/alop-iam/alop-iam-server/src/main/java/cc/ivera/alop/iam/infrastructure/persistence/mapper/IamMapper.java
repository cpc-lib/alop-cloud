package cc.ivera.alop.iam.infrastructure.persistence.mapper;

import cc.ivera.alop.iam.infrastructure.persistence.entity.CredentialStateEntity;
import cc.ivera.alop.iam.infrastructure.persistence.entity.IamSigningKeyEntity;
import cc.ivera.alop.iam.infrastructure.persistence.entity.PermissionRowEntity;
import cc.ivera.alop.iam.infrastructure.persistence.entity.PlatformUserRowEntity;
import cc.ivera.alop.iam.infrastructure.persistence.entity.RoleRowEntity;
import cc.ivera.alop.iam.infrastructure.persistence.entity.TenantUserMembershipRowEntity;
import cc.ivera.alop.iam.infrastructure.persistence.entity.TenantUserViewRowEntity;
import java.sql.Timestamp;
import java.util.Collection;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for the IAM service schema. */
public interface IamMapper {

  PlatformUserRowEntity findPlatformUserByUsername(@Param("username") String username);

  PlatformUserRowEntity findPlatformUserById(@Param("userId") long userId);

  List<TenantUserMembershipRowEntity> findActiveMembershipsByUserId(@Param("userId") long userId);

  List<RoleRowEntity> findActiveRolesByMembership(
      @Param("tenantId") long tenantId, @Param("membershipId") long membershipId);

  List<String> findEffectivePermissions(
      @Param("tenantId") long tenantId, @Param("membershipId") long membershipId);

  List<TenantUserViewRowEntity> listTenantUsers(
      @Param("tenantId") long tenantId,
      @Param("status") String status,
      @Param("keyword") String keyword,
      @Param("limit") int limit,
      @Param("offset") int offset);

  TenantUserViewRowEntity findTenantUser(
      @Param("tenantId") long tenantId, @Param("userId") long userId);

  int insertPlatformUser(
      @Param("id") long id,
      @Param("username") String username,
      @Param("passwordHash") String passwordHash);

  int insertMembershipWithDisplayName(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("userId") long userId,
      @Param("displayName") String displayName,
      @Param("primaryOrgId") Long primaryOrgId);

  int insertMembershipForProvisioning(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("userId") long userId);

  int insertMembershipWithoutDisplayName(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("userId") long userId,
      @Param("primaryOrgId") Long primaryOrgId);

  Long findMembershipId(
      @Param("tenantId") long tenantId, @Param("userId") long userId);

  TenantUserMembershipRowEntity findMembershipByTenantAndUser(
      @Param("tenantId") long tenantId, @Param("userId") long userId);

  int updateMembership(
      @Param("membershipId") long membershipId,
      @Param("tenantId") long tenantId,
      @Param("displayName") String displayName,
      @Param("status") String status,
      @Param("expectedVersion") Integer expectedVersion);

  int disableMembershipByUser(
      @Param("tenantId") long tenantId,
      @Param("userId") long userId,
      @Param("expectedVersion") Integer expectedVersion);

  int disableMembershipById(
      @Param("tenantId") long tenantId,
      @Param("membershipId") long membershipId,
      @Param("expectedVersion") Integer expectedVersion);

  int deleteUserRoles(
      @Param("tenantId") long tenantId, @Param("membershipId") long membershipId);

  int insertUserRole(
      @Param("tenantId") long tenantId,
      @Param("membershipId") long membershipId,
      @Param("roleId") long roleId);

  int upsertUserRole(
      @Param("tenantId") long tenantId,
      @Param("membershipId") long membershipId,
      @Param("roleId") long roleId);

  List<RoleRowEntity> listRoles(@Param("tenantId") long tenantId);

  int insertRole(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("roleCode") String roleCode,
      @Param("roleName") String roleName);

  RoleRowEntity findTenantAdminRole(@Param("tenantId") long tenantId);

  int updateRole(
      @Param("roleId") long roleId,
      @Param("tenantId") long tenantId,
      @Param("roleName") String roleName,
      @Param("status") String status);

  int updateRoleCas(
      @Param("roleId") long roleId,
      @Param("tenantId") long tenantId,
      @Param("roleName") String roleName,
      @Param("status") String status,
      @Param("expectedVersion") int expectedVersion);

  int deleteRolePermissions(@Param("roleId") long roleId);

  int insertRolePermission(
      @Param("roleId") long roleId, @Param("permissionId") long permissionId);

  List<PermissionRowEntity> listAllPermissions();

  List<PermissionRowEntity> findPermissionsByCodes(
      @Param("codes") Collection<String> codes);

  List<String> listGrantedPermissionCodes(@Param("roleId") long roleId);

  String findPlatformUserStatus(@Param("userId") long userId);

  int updateMembershipDisplayName(
      @Param("tenantId") long tenantId,
      @Param("userId") long userId,
      @Param("displayName") String displayName);

  CredentialStateEntity findCredentialState(@Param("userId") long userId);

  Timestamp findPlatformUserCreatedAt(@Param("userId") long userId);

  List<String> findRecentPasswordHistoryHashes(
      @Param("userId") long userId, @Param("limit") int limit);

  int updatePlatformUserPasswordHash(
      @Param("userId") long userId,
      @Param("newHash") String newHash,
      @Param("expectedOldHash") String expectedOldHash);

  int insertPasswordHistory(
      @Param("id") long id,
      @Param("userId") long userId,
      @Param("passwordHash") String passwordHash,
      @Param("createdAt") Timestamp createdAt);

  int updateCredentialStatePasswordChanged(
      @Param("userId") long userId, @Param("now") Timestamp now);

  int insertCredentialState(
      @Param("userId") long userId, @Param("now") Timestamp now);

  int insertSigningKey(
      @Param("kid") String kid,
      @Param("algorithm") String algorithm,
      @Param("publicKeyPem") String publicKeyPem,
      @Param("privateKeyCiphertext") String privateKeyCiphertext,
      @Param("status") String status,
      @Param("createdAt") Timestamp createdAt,
      @Param("activatedAt") Timestamp activatedAt,
      @Param("retiredAt") Timestamp retiredAt,
      @Param("version") int version);

  IamSigningKeyEntity findLatestActiveSigningKey();

  IamSigningKeyEntity findSigningKeyByKid(@Param("kid") String kid);

  List<IamSigningKeyEntity> findPublishableSigningKeys();

  int compareAndUpdateSigningKeyStatus(
      @Param("kid") String kid,
      @Param("expectedStatus") String expectedStatus,
      @Param("expectedVersion") int expectedVersion,
      @Param("newStatus") String newStatus);

  int compareAndUpdateSigningKeyStatusRetiring(
      @Param("kid") String kid,
      @Param("expectedStatus") String expectedStatus,
      @Param("expectedVersion") int expectedVersion,
      @Param("newStatus") String newStatus,
      @Param("retiredAt") Timestamp retiredAt);

  Long findBoundExternalIdentityUserId(
      @Param("provider") String provider,
      @Param("appId") String appId,
      @Param("openId") String openId);

  int insertExternalIdentity(
      @Param("id") long id,
      @Param("provider") String provider,
      @Param("appId") String appId,
      @Param("openId") String openId,
      @Param("unionId") String unionId,
      @Param("userId") long userId,
      @Param("now") Timestamp now);

  int revokeExternalIdentity(
      @Param("provider") String provider,
      @Param("appId") String appId,
      @Param("openId") String openId,
      @Param("userId") long userId,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") Timestamp updatedAt);

  TenantUserMembershipRowEntity findActiveMembershipAuthority(
      @Param("membershipId") long membershipId,
      @Param("tenantId") long tenantId,
      @Param("userId") long userId);

  Integer findPlatformPermission(
      @Param("userId") long userId, @Param("permissionCode") String permissionCode);

  int insertProvisioningFailureTask(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("eventId") String eventId,
      @Param("traceId") String traceId,
      @Param("errorCode") String errorCode);
}
