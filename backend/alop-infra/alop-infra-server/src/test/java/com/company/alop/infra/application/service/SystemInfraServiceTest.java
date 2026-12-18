package com.company.alop.infra.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.datascope.PermissionDataScopeInterceptor;
import com.company.alop.infra.interfaces.rest.InfraV1Controller;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SystemInfraServiceTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void managesConfigsDictsOpaqueSecretsHealthAndRuntimeMetadataWithOptimisticCas() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:infra_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE system_config (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, config_key VARCHAR(128) NOT NULL, config_value VARCHAR(1024), value_type VARCHAR(32) NOT NULL, status VARCHAR(32) NOT NULL, version INT NOT NULL, updated_at TIMESTAMP NOT NULL)");
      st.execute("CREATE TABLE system_dict (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, dict_type VARCHAR(64) NOT NULL, item_code VARCHAR(64) NOT NULL, item_label VARCHAR(128) NOT NULL, sort_order INT NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE secret_ref (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, secret_key VARCHAR(128) NOT NULL, provider VARCHAR(64) NOT NULL, vault_path VARCHAR(255) NOT NULL, key_version INT NOT NULL, masked_preview VARCHAR(64), status VARCHAR(32) NOT NULL, version INT NOT NULL, updated_at TIMESTAMP NOT NULL)");
    }

    AtomicLong ids = new AtomicLong(600L);
    SystemInfraService service = new SystemInfraService(ds, ids::incrementAndGet, Clock.systemUTC(), "alop-infra", "local");

    // Config optimistic CAS
    var c0 = service.upsertConfig(10L, "billing.grace_days", "7", "INT", null);
    assertEquals(0, c0.version());
    assertThrows(BusinessException.class, () -> service.upsertConfig(10L, "billing.grace_days", "14", "INT", 99));
    var c1 = service.upsertConfig(10L, "billing.grace_days", "14", "INT", 0);
    assertEquals("14", c1.configValue());
    assertEquals(1, c1.version());
    assertEquals(1, service.listConfigs(10L).size());

    // Dictionary
    service.createDictItem(10L, "ASSET_TYPE", "OFFICE", "Office Tower", 1);
    assertEquals(1, service.listDictItems(10L, "ASSET_TYPE").size());

    // Secret ref rejects plaintext (must be vault:// or kms://) and rotates via CAS
    assertThrows(BusinessException.class, () -> service.registerSecretRef(10L, "alipay.key", "KMS", "raw-secret-123", "****"));
    var s0 = service.registerSecretRef(10L, "alipay.key", "VAULT", "vault://kv/t10/alipay/v1", "ali***1");
    assertEquals(1, s0.keyVersion());
    var s1 = service.rotateSecretRef(10L, "alipay.key", "vault://kv/t10/alipay/v2", 0);
    assertEquals(2, s1.keyVersion());

    // Health & metadata
    var health = service.checkHealth();
    assertTrue(health.dbReachable());
    assertEquals("UP", health.status());
    assertEquals("alop-infra", service.runtimeMetadata().serviceName());

    // Controller + RBAC
    MockMvc mvc = MockMvcBuilders.standaloneSetup(new InfraV1Controller(service))
        .addInterceptors(new PermissionDataScopeInterceptor())
        .build();
    mvc.perform(get("/api/admin/v1/infra/health")).andExpect(status().isOk());
    mvc.perform(put("/api/admin/v1/infra/configs/foo")
            .contentType(MediaType.APPLICATION_JSON)
            .requestAttr(PermissionDataScopeInterceptor.TENANT_CONTEXT_ATTRIBUTE, new TenantContext(10L, 2L, 1L))
            .requestAttr(PermissionDataScopeInterceptor.PERMISSIONS_ATTRIBUTE, Set.of("asset:view"))
            .content(mapper.writeValueAsString(new InfraV1Controller.UpsertConfigReq("v", "STRING", null))))
        .andExpect(status().isForbidden());
  }
}
