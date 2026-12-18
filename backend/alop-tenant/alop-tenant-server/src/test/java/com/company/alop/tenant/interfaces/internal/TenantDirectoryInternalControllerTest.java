package com.company.alop.tenant.interfaces.internal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.company.alop.tenant.infrastructure.persistence.repository.JdbcTenantDirectoryRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class TenantDirectoryInternalControllerTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void returnsMatchingTenantsInDeterministicOrder() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:tenant_dir_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement stmt = conn.createStatement()) {
      stmt.execute("CREATE TABLE tenant (id BIGINT PRIMARY KEY, tenant_code VARCHAR(64) NOT NULL, tenant_name VARCHAR(128) NOT NULL, status VARCHAR(32) NOT NULL)");
      stmt.execute("INSERT INTO tenant (id, tenant_code, tenant_name, status) VALUES (200, 'beta', 'Beta Co', 'SUSPENDED')");
      stmt.execute("INSERT INTO tenant (id, tenant_code, tenant_name, status) VALUES (100, 'acme', 'Acme Corp', 'ACTIVE')");
    }
    MockMvc mvc = MockMvcBuilders.standaloneSetup(
        new TenantDirectoryInternalController(new JdbcTenantDirectoryRepository(ds))).build();

    MvcResult result = mvc.perform(post("/internal/tenant/v1/directory/batch-query")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"tenantIds\":[200,100,100,999]}"))
        .andExpect(status().isOk())
        .andReturn();
    JsonNode body = mapper.readTree(result.getResponse().getContentAsString());
    assertEquals(2, body.path("tenants").size());
    assertEquals(100L, body.path("tenants").get(0).path("tenantId").asLong());
    assertEquals("acme", body.path("tenants").get(0).path("tenantCode").asText());
    assertEquals("Acme Corp", body.path("tenants").get(0).path("tenantName").asText());
    assertEquals("ACTIVE", body.path("tenants").get(0).path("status").asText());
    assertEquals(200L, body.path("tenants").get(1).path("tenantId").asLong());
    assertEquals("SUSPENDED", body.path("tenants").get(1).path("status").asText());
  }

  @Test
  void rejectsInvalidRequestsAndFailsClosedOnDbError() throws Exception {
    MockMvc mvc = MockMvcBuilders.standaloneSetup(
        new TenantDirectoryInternalController(ids -> {
          throw new SQLException("boom");
        })).build();

    MvcResult r1 = mvc.perform(post("/internal/tenant/v1/directory/batch-query")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"tenantIds\":[]}"))
        .andExpect(status().isBadRequest())
        .andReturn();
    assertEquals("TENANT_INVALID_REQUEST", mapper.readTree(r1.getResponse().getContentAsString()).path("code").asText());

    MvcResult r2 = mvc.perform(post("/internal/tenant/v1/directory/batch-query")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"tenantIds\":[0]}"))
        .andExpect(status().isBadRequest())
        .andReturn();
    assertEquals("TENANT_INVALID_REQUEST", mapper.readTree(r2.getResponse().getContentAsString()).path("code").asText());

    MvcResult r3 = mvc.perform(post("/internal/tenant/v1/directory/batch-query")
            .contentType(MediaType.APPLICATION_JSON)
            .content("{\"tenantIds\":[100]}"))
        .andExpect(status().isServiceUnavailable())
        .andReturn();
    assertEquals("TENANT_UNAVAILABLE", mapper.readTree(r3.getResponse().getContentAsString()).path("code").asText());
  }
}
