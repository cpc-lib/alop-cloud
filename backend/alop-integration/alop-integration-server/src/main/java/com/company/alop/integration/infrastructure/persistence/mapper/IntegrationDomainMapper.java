package com.company.alop.integration.infrastructure.persistence.mapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Param;

/**
 * MyBatis-Plus XML mapper for integration domain aggregates:
 * external providers, credential metadata (references only), and webhook endpoints.
 * All queries and mutations are strictly tenant-scoped and use optimistic CAS versioning.
 */
public interface IntegrationDomainMapper {

  // --- ExternalProvider ---

  Map<String, Object> findProviderById(@Param("tenantId") long tenantId, @Param("id") long id);

  Map<String, Object> findProviderByCode(
      @Param("tenantId") long tenantId, @Param("providerCode") String providerCode);

  List<Map<String, Object>> findProvidersByTenant(@Param("tenantId") long tenantId);

  Integer existsProvider(@Param("tenantId") long tenantId, @Param("id") long id);

  int insertProvider(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("providerCode") String providerCode,
      @Param("displayName") String displayName,
      @Param("providerType") String providerType,
      @Param("endpointUrl") String endpointUrl,
      @Param("credentialMetadataId") long credentialMetadataId,
      @Param("status") String status,
      @Param("version") int version,
      @Param("updatedAt") LocalDateTime updatedAt);

  int updateProviderCas(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("expectedVersion") int expectedVersion,
      @Param("displayName") String displayName,
      @Param("endpointUrl") String endpointUrl,
      @Param("credentialMetadataId") long credentialMetadataId,
      @Param("status") String status,
      @Param("updatedAt") LocalDateTime updatedAt);

  // --- CredentialMetadata ---

  Map<String, Object> findCredentialById(@Param("tenantId") long tenantId, @Param("id") long id);

  List<Map<String, Object>> findCredentialsByProviderCode(
      @Param("tenantId") long tenantId, @Param("providerCode") String providerCode);

  Integer existsCredential(@Param("tenantId") long tenantId, @Param("id") long id);

  int insertCredential(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("providerCode") String providerCode,
      @Param("keyAlias") String keyAlias,
      @Param("secretReference") String secretReference,
      @Param("keyVersion") int keyVersion,
      @Param("status") String status,
      @Param("expiresAt") LocalDateTime expiresAt,
      @Param("rotatedAt") LocalDateTime rotatedAt,
      @Param("revokeReason") String revokeReason,
      @Param("version") int version);

  int updateCredentialCas(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("expectedVersion") int expectedVersion,
      @Param("secretReference") String secretReference,
      @Param("keyVersion") int keyVersion,
      @Param("status") String status,
      @Param("expiresAt") LocalDateTime expiresAt,
      @Param("rotatedAt") LocalDateTime rotatedAt,
      @Param("revokeReason") String revokeReason);

  // --- WebhookEndpoint ---

  Map<String, Object> findWebhookById(@Param("tenantId") long tenantId, @Param("id") long id);

  Map<String, Object> findWebhookByPath(
      @Param("tenantId") long tenantId, @Param("callbackPath") String callbackPath);

  List<Map<String, Object>> findWebhooksByProviderCode(
      @Param("tenantId") long tenantId, @Param("providerCode") String providerCode);

  Integer existsWebhook(@Param("tenantId") long tenantId, @Param("id") long id);

  int insertWebhook(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("providerCode") String providerCode,
      @Param("callbackPath") String callbackPath,
      @Param("signingSecretReference") String signingSecretReference,
      @Param("enabled") int enabled,
      @Param("version") int version,
      @Param("updatedAt") LocalDateTime updatedAt);

  int updateWebhookCas(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("expectedVersion") int expectedVersion,
      @Param("signingSecretReference") String signingSecretReference,
      @Param("enabled") int enabled,
      @Param("updatedAt") LocalDateTime updatedAt);
}
