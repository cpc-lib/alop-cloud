package cc.ivera.alop.tenant.interfaces.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.rpc.TenantTerminationReadinessRpcService;
import cc.ivera.alop.framework.rpc.AlopRpcSecurityContext;
import cc.ivera.alop.iam.api.rpc.IamPlatformRpcService;
import cc.ivera.alop.tenant.api.dto.TenantDirectoryItem;
import cc.ivera.alop.tenant.api.rpc.TenantInternalRpcService;
import cc.ivera.alop.tenant.application.security.PlatformActor;
import cc.ivera.alop.tenant.domain.tenant.TenantStatus;
import cc.ivera.alop.tenant.infrastructure.persistence.repository.JdbcSupportSessionRepository;
import cc.ivera.alop.tenant.infrastructure.security.DubboCompositeTenantTerminationReadinessChecker;
import cc.ivera.alop.tenant.infrastructure.security.DubboIamPlatformAuthorizationAdapter;
import java.net.ServerSocket;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.apache.dubbo.config.ApplicationConfig;
import org.apache.dubbo.config.ProtocolConfig;
import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.config.RegistryConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.bootstrap.DubboBootstrap;
import org.apache.dubbo.rpc.RpcContext;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class TenantDubboRpcLoopbackTest {

  private static final String STRONG_TOKEN =
      "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.parse("2026-12-30T12:00:00Z"), ZoneOffset.UTC);

  @AfterEach
  void tearDown() {
    AlopRpcSecurityContext.reset();
    RpcContext.removeClientAttachment();
    RpcContext.removeServerAttachment();
  }

  @Test
  void realTripleLoopbackVerifies8DomainGroupRoutedTerminationReadinessAndTenantInternalRpc()
      throws Exception {
    AlopRpcSecurityContext.configure(
        "alop-tenant-test",
        true,
        STRONG_TOKEN,
        Set.of("authorizePlatform", "batchQueryDirectory", "createSupportSession", "revokeSupportSession"),
        null);

    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:tenant_rpc_" + UUID.randomUUID().toString().replace("-", "")
        + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement st = conn.createStatement()) {
      st.execute("""
          CREATE TABLE support_session (
            id BIGINT PRIMARY KEY,
            platform_user_id BIGINT NOT NULL,
            tenant_id BIGINT NOT NULL,
            reason VARCHAR(512) NOT NULL,
            permissions_json VARCHAR(1024) NOT NULL,
            start_time TIMESTAMP NOT NULL,
            expire_time TIMESTAMP NOT NULL,
            status VARCHAR(32) NOT NULL,
            created_at TIMESTAMP NOT NULL
          )
          """);
    }

    AtomicLong ids = new AtomicLong(800L);
    TenantInternalRpcServiceImpl tenantRpcImpl = new TenantInternalRpcServiceImpl(
        tenantIds -> List.of(new TenantDirectoryItem(100L, "spruce", "云杉资管", "ACTIVE")),
        new JdbcSupportSessionRepository(ds, ids::incrementAndGet),
        tenantId -> tenantId == 100L ? Optional.of(TenantStatus.ACTIVE) : Optional.empty(),
        FIXED_CLOCK);

    IamPlatformRpcService iamStub = new IamPlatformRpcService() {
      @Override
      public PlatformAuthorizeReply authorizePlatform(PlatformAuthorizeRequest request) {
        if ("Bearer ok-platform-jwt".equals(request.authorizationHeader())) {
          return PlatformAuthorizeReply.allowed(777L, request.permissionCode());
        }
        return PlatformAuthorizeReply.denied(403, "TENANT_ACCESS_DENIED");
      }

      @Override
      public MembershipVerifyReply verifyMembership(MembershipVerifyRequest request) {
        return MembershipVerifyReply.allowed(777L, request.selectedTenantId(), 1L);
      }
    };

    int port;
    try (ServerSocket ss = new ServerSocket(0)) {
      port = ss.getLocalPort();
    }

    List<String> groups = List.of(
        TenantTerminationReadinessRpcService.GROUP_AGREEMENT,
        TenantTerminationReadinessRpcService.GROUP_BILLING,
        TenantTerminationReadinessRpcService.GROUP_TAX,
        TenantTerminationReadinessRpcService.GROUP_PAYMENT,
        TenantTerminationReadinessRpcService.GROUP_FINANCE,
        TenantTerminationReadinessRpcService.GROUP_INVOICE,
        TenantTerminationReadinessRpcService.GROUP_AP,
        TenantTerminationReadinessRpcService.GROUP_OWNER_SETTLEMENT);
    AtomicBoolean financeBlocked = new AtomicBoolean(false);

    DubboBootstrap bootstrap = DubboBootstrap.newInstance();
    try {
      ApplicationConfig app = new ApplicationConfig("alop-tenant-rpc-loopback");
      app.setQosEnable(false);
      RegistryConfig noReg = new RegistryConfig(RegistryConfig.NO_AVAILABLE);
      ProtocolConfig tri = new ProtocolConfig("tri", port);
      tri.setHost("127.0.0.1");
      tri.setPreferSerialization("fastjson2,hessian2");

      bootstrap.application(app).registry(noReg).protocol(tri);

      ServiceConfig<TenantInternalRpcService> tenantSvc = new ServiceConfig<>();
      tenantSvc.setInterface(TenantInternalRpcService.class);
      tenantSvc.setVersion("1.0.0");
      tenantSvc.setGroup("alop");
      tenantSvc.setRef(tenantRpcImpl);
      tenantSvc.setRegistry(noReg);
      tenantSvc.setProtocol(tri);
      bootstrap.service(tenantSvc);

      ServiceConfig<IamPlatformRpcService> iamSvc = new ServiceConfig<>();
      iamSvc.setInterface(IamPlatformRpcService.class);
      iamSvc.setVersion("1.0.0");
      iamSvc.setGroup("alop");
      iamSvc.setRef(iamStub);
      iamSvc.setRegistry(noReg);
      iamSvc.setProtocol(tri);
      bootstrap.service(iamSvc);

      for (String grp : groups) {
        ServiceConfig<TenantTerminationReadinessRpcService> rdSvc = new ServiceConfig<>();
        rdSvc.setInterface(TenantTerminationReadinessRpcService.class);
        rdSvc.setVersion("1.0.0");
        rdSvc.setGroup(grp);
        rdSvc.setRef(tenantId -> {
          if (TenantTerminationReadinessRpcService.GROUP_FINANCE.equals(grp) && financeBlocked.get()) {
            return TenantTerminationReadinessRpcService.TerminationReadinessReply.blocked(
                grp, tenantId, List.of("open_receivables"));
          }
          return TenantTerminationReadinessRpcService.TerminationReadinessReply.ready(grp, tenantId);
        });
        rdSvc.setRegistry(noReg);
        rdSvc.setProtocol(tri);
        bootstrap.service(rdSvc);
      }

      bootstrap.start();

      // 1. DubboIamPlatformAuthorizationAdapter over real Triple wire
      ReferenceConfig<IamPlatformRpcService> iamRef = new ReferenceConfig<>();
      iamRef.setInterface(IamPlatformRpcService.class);
      iamRef.setVersion("1.0.0");
      iamRef.setGroup("alop");
      iamRef.setUrl("tri://127.0.0.1:" + port);
      iamRef.setRetries(0);
      iamRef.setTimeout(5000);
      iamRef.setApplication(app);

      DubboIamPlatformAuthorizationAdapter authAdapter =
          new DubboIamPlatformAuthorizationAdapter(iamRef.get());
      PlatformActor actor = authAdapter.authorize("Bearer ok-platform-jwt", "platform:tenant:terminate");
      assertEquals(777L, actor.userId());
      BusinessException denied = assertThrows(
          BusinessException.class,
          () -> authAdapter.authorize("Bearer bad-jwt", "platform:tenant:terminate"));
      assertEquals(CommonErrors.TENANT_ACCESS_DENIED.code(), denied.error().code());

      // 2. TenantInternalRpcServiceImpl support session create + revoke + admission over real Triple wire
      ReferenceConfig<TenantInternalRpcService> tenantRef = new ReferenceConfig<>();
      tenantRef.setInterface(TenantInternalRpcService.class);
      tenantRef.setVersion("1.0.0");
      tenantRef.setGroup("alop");
      tenantRef.setUrl("tri://127.0.0.1:" + port);
      tenantRef.setRetries(0);
      tenantRef.setTimeout(5000);
      tenantRef.setApplication(app);
      TenantInternalRpcService tenantProxy = tenantRef.get();

      var dirReply = tenantProxy.batchQueryDirectory(
          new TenantInternalRpcService.DirectoryBatchRequest(List.of(100L)));
      assertTrue(dirReply.ok());
      assertEquals(1, dirReply.tenants().size());

      var ssCreated = tenantProxy.createSupportSession(
          new TenantInternalRpcService.CreateSupportSessionRequest(
              777L, 100L, "线上核账", "[\"finance:read\"]", "2026-12-30T14:00:00Z"));
      assertTrue(ssCreated.ok());
      assertEquals("801", ssCreated.sessionId());
      assertTrue(tenantProxy.revokeSupportSession("801").revoked());
      assertFalse(tenantProxy.revokeSupportSession("801").revoked());

      var admOk = cc.ivera.alop.framework.rpc.RpcTenantContext.withTenant(
          100L, () -> tenantProxy.verifyAdmission(100L));
      assertTrue(admOk.admitted());

      // 3. All 8 group-routed TenantTerminationReadinessRpcService providers aggregated fail-closed
      List<TenantTerminationReadinessRpcService> readinessProxies = new ArrayList<>();
      for (String grp : groups) {
        ReferenceConfig<TenantTerminationReadinessRpcService> ref = new ReferenceConfig<>();
        ref.setInterface(TenantTerminationReadinessRpcService.class);
        ref.setVersion("1.0.0");
        ref.setGroup(grp);
        ref.setUrl("tri://127.0.0.1:" + port);
        ref.setRetries(0);
        ref.setTimeout(5000);
        ref.setApplication(app);
        readinessProxies.add(ref.get());
      }
      DubboCompositeTenantTerminationReadinessChecker readinessChecker =
          new DubboCompositeTenantTerminationReadinessChecker(readinessProxies);

      assertTrue(readinessChecker.check(100L).isReady());

      // If any 1 of the 8 domains reports a blocker -> aggregator strictly returns blocked()
      financeBlocked.set(true);
      assertFalse(readinessChecker.check(100L).isReady());
    } finally {
      bootstrap.stop();
    }
  }
}
