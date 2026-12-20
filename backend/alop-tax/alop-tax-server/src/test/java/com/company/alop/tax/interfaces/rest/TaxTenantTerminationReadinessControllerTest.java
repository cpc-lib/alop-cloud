package com.company.alop.tax.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.Statement;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class TaxTenantTerminationReadinessControllerTest {

  @Test
  void ignoresGlobalRulesAndBlocksOnActiveTenantTaxRules() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:taxready_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE tax_rule (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("INSERT INTO tax_rule VALUES (1, 0, 'ACTIVE')");
      st.execute("INSERT INTO tax_rule VALUES (2, 10, 'ACTIVE')");
      st.execute("INSERT INTO tax_rule VALUES (3, 20, 'INACTIVE')");
    }

    var uncfg = new TaxTenantTerminationReadinessController(ds, "");
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, uncfg.check("tok", 10L).getStatusCode());

    var ctrl = new TaxTenantTerminationReadinessController(ds, "secret-tok");
    assertEquals(HttpStatus.FORBIDDEN, ctrl.check("bad", 10L).getStatusCode());

    assertFalse((Boolean) ctrl.check("secret-tok", 10L).getBody().get("ready"));
    assertTrue((Boolean) ctrl.check("secret-tok", 20L).getBody().get("ready"));
  }
}
