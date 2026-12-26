package cc.ivera.alop.ap.interfaces.rest;

import cc.ivera.alop.ap.infrastructure.persistence.mapper.ApMapper;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.framework.security.InternalTokenVerifier;
import java.util.ArrayList;
import java.util.List;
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
 * Read-only internal probe reporting whether a tenant has unsettled payables or in-flight payment requests
 * blocking termination finalization.
 */
@RestController
@RequestMapping("/internal/ap/v1")
public class ApTenantTerminationReadinessController {

  private final SqlSessionFactory sqlSessionFactory;
  private final InternalTokenVerifier tokenVerifier;

  public ApTenantTerminationReadinessController(DataSource dataSource, String internalAuthToken) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(ApMapper.class),
        List.of("mapper/ApMapper.xml")), internalAuthToken);
  }

  @Autowired
  public ApTenantTerminationReadinessController(
      SqlSessionFactory sqlSessionFactory,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.tokenVerifier = new InternalTokenVerifier(internalAuthToken);
  }

  public record ReadinessResponse(
      String service, Long tenantId, Boolean ready, List<String> blockers, String code, String message) {
    static ReadinessResponse error(String code, String message) {
      return new ReadinessResponse(null, null, null, null, code, message);
    }
  }

  @GetMapping("/tenant-termination-readiness")
  public ResponseEntity<ReadinessResponse> check(
      @RequestHeader(value = InternalTokenVerifier.HEADER_NAME, required = false) String token,
      @RequestParam(value = "tenantId", defaultValue = "0") long tenantId) {
    InternalTokenVerifier.Result auth = tokenVerifier.verify(token);
    if (auth == InternalTokenVerifier.Result.NOT_CONFIGURED) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ReadinessResponse.error("INTERNAL_AUTH_NOT_CONFIGURED", "Internal auth token is not configured"));
    }
    if (auth == InternalTokenVerifier.Result.DENIED) {
      return ResponseEntity.status(HttpStatus.FORBIDDEN)
          .body(ReadinessResponse.error("INTERNAL_ACCESS_DENIED", "Invalid internal auth token"));
    }
    if (tenantId <= 0) {
      return ResponseEntity.badRequest()
          .body(ReadinessResponse.error("INVALID_TENANT_ID", "tenantId must be positive"));
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      ApMapper mapper = session.getMapper(ApMapper.class);
      List<String> blockers = new ArrayList<>();
      if (mapper.countOpenPayables(tenantId) > 0) {
        blockers.add("open_payables");
      }
      if (mapper.countOpenPaymentRequests(tenantId) > 0) {
        blockers.add("open_payment_requests");
      }
      return ResponseEntity.ok(new ReadinessResponse("alop-ap", tenantId, blockers.isEmpty(), blockers, null, null));
    } catch (RuntimeException ex) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
          .body(ReadinessResponse.error("READINESS_CHECK_UNAVAILABLE", "AP readiness probe unavailable"));
    }
  }
}
