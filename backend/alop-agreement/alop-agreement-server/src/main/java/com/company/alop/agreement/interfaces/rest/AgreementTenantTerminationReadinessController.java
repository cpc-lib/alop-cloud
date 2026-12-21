package com.company.alop.agreement.interfaces.rest;

import com.company.alop.agreement.infrastructure.persistence.mapper.AgreementMapper;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.framework.security.InternalTokenVerifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Read-only internal probe reporting whether a tenant has any open agreements,
 * pending agreement changes, or incomplete handovers blocking termination finalization.
 */
@RestController
@RequestMapping("/internal/agreement/v1")
public class AgreementTenantTerminationReadinessController {

  private final SqlSessionFactory sqlSessionFactory;
  private final InternalTokenVerifier tokenVerifier;

  public AgreementTenantTerminationReadinessController(
      DataSource dataSource,
      String internalAuthToken) {
    this(
        MybatisSqlSessionFactoryHelper.build(
            Objects.requireNonNull(dataSource, "dataSource must not be null"),
            List.of(AgreementMapper.class),
            List.of("mapper/AgreementMapper.xml")),
        internalAuthToken);
  }

  @Autowired
  public AgreementTenantTerminationReadinessController(
      SqlSessionFactory sqlSessionFactory,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.tokenVerifier = new InternalTokenVerifier(internalAuthToken);
  }

  @GetMapping("/tenant-termination-readiness")
  public ResponseEntity<Map<String, Object>> check(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestParam(value = "tenantId", defaultValue = "0") long tenantId) {
    InternalTokenVerifier.Result auth = tokenVerifier.verify(token);
    if (auth == InternalTokenVerifier.Result.NOT_CONFIGURED) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "INTERNAL_AUTH_NOT_CONFIGURED", "message", "Internal auth token is not configured"));
    }
    if (auth == InternalTokenVerifier.Result.DENIED) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(Map.of("code", "INTERNAL_ACCESS_DENIED", "message", "Invalid internal auth token"));
    }
    if (tenantId <= 0) {
      return ResponseEntity.badRequest()
          .body(Map.of("code", "INVALID_TENANT_ID", "message", "tenantId must be positive"));
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      AgreementMapper mapper = session.getMapper(AgreementMapper.class);
      List<String> blockers = new ArrayList<>();
      if (mapper.countActiveAgreements(tenantId) > 0) blockers.add("active_agreements");
      if (mapper.countOpenAgreementChanges(tenantId) > 0) blockers.add("open_agreement_changes");
      if (mapper.countOpenHandovers(tenantId) > 0) blockers.add("open_handovers");
      if (mapper.countOpenSaleSubscriptions(tenantId) > 0) blockers.add("open_sale_subscriptions");
      if (mapper.countOpenSaleContracts(tenantId) > 0) blockers.add("open_sale_contracts");
      if (mapper.countUnknownSaleFilings(tenantId) > 0) blockers.add("unknown_sale_filings");
      if (mapper.countOpenSaleCancellations(tenantId) > 0) blockers.add("open_sale_cancellations");
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("service", "alop-agreement");
      body.put("tenantId", tenantId);
      body.put("ready", blockers.isEmpty());
      body.put("blockers", blockers);
      return ResponseEntity.ok(body);
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(Map.of("code", "READINESS_CHECK_UNAVAILABLE", "message", "Agreement readiness probe unavailable"));
    }
  }
}
