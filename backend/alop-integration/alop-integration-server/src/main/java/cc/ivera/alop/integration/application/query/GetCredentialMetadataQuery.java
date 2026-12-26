package cc.ivera.alop.integration.application.query;

/** Tenant-scoped query to fetch credential metadata by provider code or id. */
public record GetCredentialMetadataQuery(long tenantId, long credentialMetadataId) {
}
