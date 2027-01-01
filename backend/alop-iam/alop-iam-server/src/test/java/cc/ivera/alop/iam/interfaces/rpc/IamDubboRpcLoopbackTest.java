package cc.ivera.alop.iam.interfaces.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.tenant.TenantContext;
import cc.ivera.alop.framework.rpc.AlopRpcSecurityContext;
import cc.ivera.alop.framework.rpc.RpcContextKeys;
import cc.ivera.alop.framework.rpc.RpcTenantContext;
import cc.ivera.alop.iam.api.rpc.IamPlatformRpcService;
import cc.ivera.alop.iam.api.rpc.IamPlatformRpcService.MembershipVerifyReply;
import cc.ivera.alop.iam.api.rpc.IamPlatformRpcService.MembershipVerifyRequest;
import cc.ivera.alop.iam.api.rpc.IamPlatformRpcService.PlatformAuthorizeReply;
import cc.ivera.alop.iam.api.rpc.IamPlatformRpcService.PlatformAuthorizeRequest;
import cc.ivera.alop.iam.application.service.MembershipVerificationPort;
import cc.ivera.alop.iam.application.service.PlatformAuthorizationDecision;
import cc.ivera.alop.iam.application.service.PlatformAuthorizationService;
import cc.ivera.alop.iam.application.service.SupportSessionStore;
import cc.ivera.alop.iam.infrastructure.client.DubboTenantDirectoryClient;
import cc.ivera.alop.iam.infrastructure.client.DubboTenantSupportSessionStore;
import cc.ivera.alop.tenant.api.dto.TenantDirectoryItem;
import cc.ivera.alop.tenant.api.rpc.TenantInternalRpcService;
import java.net.ServerSocket;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.dubbo.config.ApplicationConfig;
import org.apache.dubbo.config.ProtocolConfig;
import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.config.RegistryConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.bootstrap.DubboBootstrap;
import org.apache.dubbo.rpc.RpcContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

class IamDubboRpcLoopbackTest {

  private static final String STRONG_TOKEN =
      "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

  @AfterEach
  void tearDown() {
    AlopRpcSecurityContext.reset();
    RpcContext.removeClientAttachment();
    RpcContext.removeServerAttachment();
  }

  @Test
  void realTripleLoopbackVerifiesIamPlatformAndTenantDirectorySupportSessionRpcs() throws Exception {
    AlopRpcSecurityContext.configure(
        "alop-iam-test",
        true,
        STRONG_TOKEN,
        Set.of("authorizePlatform", "batchQueryDirectory", "createSupportSession", "revokeSupportSession"),
        null);

    int port;
    try (ServerSocket ss = new ServerSocket(0)) {
      port = ss.getLocalPort();
    }

    AtomicReference<String> seenTokenInIam = new AtomicReference<>("not-stripped");
    PlatformAuthorizationService platformAuthSvc = (token, perm) -> {
      seenTokenInIam.set(RpcContext.getServerAttachment().getAttachment(RpcContextKeys.INTERNAL_TOKEN));
      if ("valid-jwt".equals(token) && "platform:tenant:manage".equals(perm)) {
        return new PlatformAuthorizationDecision(9001L, perm);
      }
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    };
    MembershipVerificationPort membershipSvc = (token, selectedTenantId) ->
        new TenantContext(selectedTenantId, 5001L, 1001L);

    IamPlatformRpcServiceImpl iamImpl = new IamPlatformRpcServiceImpl(
        fixedProvider(platformAuthSvc), fixedProvider(membershipSvc));

    TenantInternalRpcService tenantStub = new TenantInternalRpcService() {
      @Override
      public DirectoryBatchReply batchQueryDirectory(DirectoryBatchRequest request) {
        return DirectoryBatchReply.success(List.of(
            new DirectoryEntry(100L, "spruce", "云杉资管", "ACTIVE"),
            new DirectoryEntry(200L, "cedar", "雪松地产", "SUSPENDED")));
      }

      @Override
      public SupportSessionReply createSupportSession(CreateSupportSessionRequest request) {
        return SupportSessionReply.success(
            "77",
            request.tenantId(),
            request.platformUserId(),
            "ACTIVE",
            request.reason(),
            request.permissionsJson(),
            request.expireTimeIso(),
            "2026-12-30T10:00:00Z");
      }

      @Override
      public RevokeSupportSessionReply revokeSupportSession(String sessionId) {
        return "77".equals(sessionId)
            ? RevokeSupportSessionReply.revokedOk()
            : RevokeSupportSessionReply.notActiveOrMissing(404, "SUPPORT_SESSION_NOT_FOUND");
      }

      @Override
      public TenantAdmissionReply verifyAdmission(long tenantId) {
        return TenantAdmissionReply.admitted(tenantId, "ACTIVE");
      }
    };

    DubboBootstrap bootstrap = DubboBootstrap.newInstance();
    try {
      ApplicationConfig app = new ApplicationConfig("alop-iam-rpc-loopback");
      app.setQosEnable(false);
      RegistryConfig noReg = new RegistryConfig(RegistryConfig.NO_AVAILABLE);
      ProtocolConfig tri = new ProtocolConfig("tri", port);
      tri.setHost("127.0.0.1");
      tri.setPreferSerialization("fastjson2,hessian2");

      ServiceConfig<IamPlatformRpcService> iamSvcCfg = new ServiceConfig<>();
      iamSvcCfg.setInterface(IamPlatformRpcService.class);
      iamSvcCfg.setVersion("1.0.0");
      iamSvcCfg.setGroup("alop");
      iamSvcCfg.setRef(iamImpl);
      iamSvcCfg.setRegistry(noReg);
      iamSvcCfg.setProtocol(tri);

      ServiceConfig<TenantInternalRpcService> tenantSvcCfg = new ServiceConfig<>();
      tenantSvcCfg.setInterface(TenantInternalRpcService.class);
      tenantSvcCfg.setVersion("1.0.0");
      tenantSvcCfg.setGroup("alop");
      tenantSvcCfg.setRef(tenantStub);
      tenantSvcCfg.setRegistry(noReg);
      tenantSvcCfg.setProtocol(tri);

      bootstrap.application(app).registry(noReg).protocol(tri)
          .service(iamSvcCfg).service(tenantSvcCfg).start();

      ReferenceConfig<IamPlatformRpcService> iamRef = new ReferenceConfig<>();
      iamRef.setInterface(IamPlatformRpcService.class);
      iamRef.setVersion("1.0.0");
      iamRef.setGroup("alop");
      iamRef.setUrl("tri://127.0.0.1:" + port);
      iamRef.setRetries(0);
      iamRef.setTimeout(5000);
      iamRef.setApplication(app);

      ReferenceConfig<TenantInternalRpcService> tenantRef = new ReferenceConfig<>();
      tenantRef.setInterface(TenantInternalRpcService.class);
      tenantRef.setVersion("1.0.0");
      tenantRef.setGroup("alop");
      tenantRef.setUrl("tri://127.0.0.1:" + port);
      tenantRef.setRetries(0);
      tenantRef.setTimeout(5000);
      tenantRef.setApplication(app);

      IamPlatformRpcService iamProxy = iamRef.get();
      TenantInternalRpcService tenantProxy = tenantRef.get();

      // 1. Platform authorize succeeds without x-tenant-id (exempt) and strips x-internal-token
      PlatformAuthorizeReply okAuth = iamProxy.authorizePlatform(
          new PlatformAuthorizeRequest("Bearer valid-jwt", "platform:tenant:manage"));
      assertTrue(okAuth.ok());
      assertEquals(9001L, okAuth.userId());
      assertNull(seenTokenInIam.get(), "x-internal-token must be stripped before provider logic");

      PlatformAuthorizeReply badJwt = iamProxy.authorizePlatform(
          new PlatformAuthorizeRequest("Bearer forged", "platform:tenant:manage"));
      assertFalse(badJwt.ok());
      assertEquals(403, badJwt.httpStatus());

      // 2. verifyMembership requires positive x-tenant-id (not exempt)
      MembershipVerifyReply memOk = RpcTenantContext.withTenant(100L, () ->
          iamProxy.verifyMembership(new MembershipVerifyRequest("Bearer valid-jwt", 100L)));
      assertTrue(memOk.ok());
      assertEquals(5001L, memOk.membershipId());

      // 3. DubboTenantDirectoryClient & DubboTenantSupportSessionStore over real Triple wire
      DubboTenantDirectoryClient dirClient = new DubboTenantDirectoryClient(tenantProxy);
      Map<Long, TenantDirectoryItem> dirMap = dirClient.batchQuery(List.of(100L, 200L));
      assertEquals(2, dirMap.size());
      assertEquals("云杉资管", dirMap.get(100L).tenantName());

      DubboTenantSupportSessionStore ssStore = new DubboTenantSupportSessionStore(tenantProxy);
      SupportSessionStore.StoredSupportSession created = ssStore.create(
          9001L, 100L, "排查账单", "finance:read", Instant.parse("2026-12-31T00:00:00Z"));
      assertEquals("77", created.sessionId());
      assertTrue(ssStore.revoke("77"));
      assertFalse(ssStore.revoke("999"));

      // 4. Missing/invalid internal token fails closed with INTERNAL_AUTH_FAILED
      DubboTenantDirectoryClient untrustedClient = new DubboTenantDirectoryClient(
          new TenantInternalRpcService() {
            @Override
            public DirectoryBatchReply batchQueryDirectory(DirectoryBatchRequest request) {
              throw new org.apache.dubbo.rpc.RpcException(
                  org.apache.dubbo.rpc.RpcException.FORBIDDEN_EXCEPTION, "INTERNAL_TOKEN_REQUIRED");
            }

            @Override
            public SupportSessionReply createSupportSession(CreateSupportSessionRequest request) {
              throw new org.apache.dubbo.rpc.RpcException(
                  org.apache.dubbo.rpc.RpcException.FORBIDDEN_EXCEPTION, "INTERNAL_TOKEN_REQUIRED");
            }

            @Override
            public RevokeSupportSessionReply revokeSupportSession(String sessionId) {
              throw new org.apache.dubbo.rpc.RpcException(
                  org.apache.dubbo.rpc.RpcException.FORBIDDEN_EXCEPTION, "INTERNAL_TOKEN_REQUIRED");
            }

            @Override
            public TenantAdmissionReply verifyAdmission(long tenantId) {
              throw new org.apache.dubbo.rpc.RpcException(
                  org.apache.dubbo.rpc.RpcException.FORBIDDEN_EXCEPTION, "INTERNAL_TOKEN_REQUIRED");
            }
          });
      BusinessException authEx = assertThrows(
          BusinessException.class, () -> untrustedClient.batchQuery(List.of(100L)));
      assertEquals(CommonErrors.INTERNAL_AUTH_FAILED.code(), authEx.error().code());
    } finally {
      bootstrap.stop();
    }
  }

  private static <T> ObjectProvider<T> fixedProvider(T instance) {
    return new ObjectProvider<>() {
      @Override public T getObject(Object... args) { return instance; }
      @Override public T getIfAvailable() { return instance; }
      @Override public T getIfUnique() { return instance; }
      @Override public T getObject() { return instance; }
    };
  }
}
