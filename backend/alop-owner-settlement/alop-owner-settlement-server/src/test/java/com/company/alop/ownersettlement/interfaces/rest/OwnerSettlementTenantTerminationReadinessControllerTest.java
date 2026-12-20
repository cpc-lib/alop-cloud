package com.company.alop.ownersettlement.interfaces.rest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.Connection;
import java.sql.Statement;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class OwnerSettlementTenantTerminationReadinessControllerTest {

  @Test
  void enforcesFailClosedTokenAndDetectsOpenOwnerBatches() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:osready_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("CREATE TABLE owner_operating_agreement (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("CREATE TABLE owner_settlement_batch (id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, status VARCHAR(32) NOT NULL)");
      st.execute("INSERT INTO owner_operating_agreement VALUES (1, 10, 'ACTIVE')");
      st.execute("INSERT INTO owner_settlement_batch VALUES (2, 10, 'DRAFT')");
      st.execute("INSERT INTO owner_settlement_batch VALUES (3, 20, 'SETTLED')");
    }

    var uncfg = new OwnerSettlementTenantTerminationReadinessController(ds, "");
    assertEquals(HttpStatus.SERVICE_UNAVAILABLE, uncfg.check("tok", 10L).getStatusCode());

    var ctrl = new OwnerSettlementTenantTerminationReadinessController(ds, "secret-tok");
    assertEquals(HttpStatus.FORBIDDEN, ctrl.check("bad", 10L).getStatusCode());

    var blocked = ctrl.check("secret-tok", 10L);
    assertEquals(HttpStatus.OK, blocked.getStatusCode());
    assertFalse((Boolean) blocked.getBody().get("ready"));

    var ready = ctrl.check("secret-tok", 20L);
    assertEquals(HttpStatus.OK, ready.getStatusCode());
    assertTrue((Boolean) ready.getBody().get("ready"));
  }
}
