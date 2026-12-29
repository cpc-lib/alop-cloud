package cc.ivera.alop.framework.rpc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import com.alibaba.csp.sentinel.adapter.dubbo3.config.DubboAdapterGlobalConfig;
import com.alibaba.csp.sentinel.slots.block.RuleConstant;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeException;
import com.alibaba.csp.sentinel.slots.block.flow.FlowException;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRule;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.io.Serializable;
import java.net.ServerSocket;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.apache.dubbo.config.ApplicationConfig;
import org.apache.dubbo.config.ProtocolConfig;
import org.apache.dubbo.config.ReferenceConfig;
import org.apache.dubbo.config.RegistryConfig;
import org.apache.dubbo.config.ServiceConfig;
import org.apache.dubbo.config.bootstrap.DubboBootstrap;
import org.apache.dubbo.rpc.AsyncRpcResult;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcContext;
import org.apache.dubbo.rpc.RpcException;
import org.apache.dubbo.rpc.RpcInvocation;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

class AlopDubboRpcTest {

  private static final String STRONG_TOKEN = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";

  public record EchoReply(long tenantId, String message, String seenToken, String seenTraceId, List<Long> orgIds)
      implements Serializable {
    public EchoReply {
      orgIds = orgIds == null ? new java.util.ArrayList<>() : new java.util.ArrayList<>(orgIds);
    }
  }

  public interface SampleEchoRpcService {
    EchoReply echo(long tenantId, String message);
  }

  @AfterEach
  void tearDown() {
    AlopRpcSecurityContext.reset();
    FlowRuleManager.loadRules(List.of());
    RpcContext.removeClientAttachment();
    RpcContext.removeServerAttachment();
    MDC.clear();
  }

  @Test
  void securityPropertiesFailFastOnUnsafeTokens() {
    AlopRpcProperties.Security sec = new AlopRpcProperties.Security();
    assertThrows(IllegalArgumentException.class, () -> sec.validateIfEnabled(true, ""));
    assertThrows(IllegalArgumentException.class, () -> sec.validateIfEnabled(true, "CHANGE_ME"));
    assertThrows(IllegalArgumentException.class, () -> sec.validateIfEnabled(true, "short-token"));
    sec.validateIfEnabled(true, STRONG_TOKEN);
    sec.validateIfEnabled(false, "");
  }

  @Test
  void providerAndConsumerFiltersEnforceStrongTokenTenantAndStripSecret() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    AlopRpcSecurityContext.configure("alop-finance", true, STRONG_TOKEN, Set.of("pingHealth"), registry);

    AlopDubboConsumerAuthFilter consumerFilter = new AlopDubboConsumerAuthFilter();
    AlopDubboProviderAuthFilter providerFilter = new AlopDubboProviderAuthFilter();

    AtomicReference<String> handlerSeenToken = new AtomicReference<>("unset");
    AtomicReference<String> handlerSeenMdc = new AtomicReference<>();

    Invoker<SampleEchoRpcService> terminalInvoker = new StubInvoker<>(SampleEchoRpcService.class, inv -> {
      handlerSeenToken.set(inv.getAttachment(RpcContextKeys.INTERNAL_TOKEN));
      handlerSeenMdc.set(MDC.get(RpcContextKeys.MDC_TRACE_ID));
      return AsyncRpcResult.newDefaultAsyncResult("ok", inv);
    });

    // 1. Consumer attaches token, tenant, traceId -> Provider verifies, strips token, sets MDC
    MDC.put(RpcContextKeys.MDC_TRACE_ID, "trace-rpc-100");
    RpcInvocation okInv = new RpcInvocation("echo", SampleEchoRpcService.class.getName(),
        SampleEchoRpcService.class.getName(), new Class<?>[] {long.class, String.class},
        new Object[] {100L, "hello"});
    Result okRes = RpcTenantContext.withTenant(100L, () ->
        consumerFilter.invoke(
            new StubInvoker<>(SampleEchoRpcService.class, i -> providerFilter.invoke(terminalInvoker, i)),
            okInv));
    assertEquals("ok", okRes.getValue());
    assertNull(handlerSeenToken.get(), "Raw internal token must be stripped before provider handler");
    assertEquals("trace-rpc-100", handlerSeenMdc.get());

    // 2. Missing/wrong token fails closed with INTERNAL_TOKEN_REQUIRED
    RpcInvocation badTok = new RpcInvocation("echo", SampleEchoRpcService.class.getName(),
        SampleEchoRpcService.class.getName(), new Class<?>[] {long.class, String.class},
        new Object[] {100L, "hello"});
    badTok.setAttachment(RpcContextKeys.INTERNAL_TOKEN, "wrong");
    badTok.setAttachment(RpcContextKeys.TENANT_ID, "100");
    RpcException exTok = assertThrows(RpcException.class, () -> providerFilter.invoke(terminalInvoker, badTok));
    assertTrue(exTok.getMessage().contains("INTERNAL_TOKEN_REQUIRED"));

    // 3. Valid token but missing tenant fails closed with INTERNAL_TENANT_REQUIRED
    RpcInvocation noTenant = new RpcInvocation("echo", SampleEchoRpcService.class.getName(),
        SampleEchoRpcService.class.getName(), new Class<?>[] {long.class, String.class},
        new Object[] {100L, "hello"});
    noTenant.setAttachment(RpcContextKeys.INTERNAL_TOKEN, STRONG_TOKEN);
    RpcException exTenant = assertThrows(RpcException.class, () -> providerFilter.invoke(terminalInvoker, noTenant));
    assertTrue(exTenant.getMessage().contains("INTERNAL_TENANT_REQUIRED"));

    // 4. Exempt method allowed without tenant header when token is valid
    RpcInvocation exempt = new RpcInvocation("pingHealth", SampleEchoRpcService.class.getName(),
        SampleEchoRpcService.class.getName(), new Class<?>[0], new Object[0]);
    exempt.setAttachment(RpcContextKeys.INTERNAL_TOKEN, STRONG_TOKEN);
    assertEquals("ok", providerFilter.invoke(terminalInvoker, exempt).getValue());

    assertEquals(1.0, registry.counter("alop.rpc.auth.rejected",
        "service", "alop-finance", "reason", "token",
        "method", SampleEchoRpcService.class.getName() + "#echo").count());
    assertEquals(1.0, registry.counter("alop.rpc.auth.rejected",
        "service", "alop-finance", "reason", "tenant",
        "method", SampleEchoRpcService.class.getName() + "#echo").count());
  }

  @Test
  void sentinelDubboFallbackFailsClosedAndRecordsMetrics() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    AlopRpcSecurityContext.configure("alop-invoice", true, STRONG_TOKEN, Set.of(), registry);

    Invoker<SampleEchoRpcService> invoker = new StubInvoker<>(SampleEchoRpcService.class,
        inv -> AsyncRpcResult.newDefaultAsyncResult("never", inv));
    RpcInvocation invocation = new RpcInvocation("echo", SampleEchoRpcService.class.getName(),
        SampleEchoRpcService.class.getName(), new Class<?>[] {long.class, String.class},
        new Object[] {100L, "hi"});

    AlopDubboSentinelFallback consumerFallback = new AlopDubboSentinelFallback("consumer");
    Result flowRes = consumerFallback.handle(invoker, invocation, new FlowException("qps"));
    assertTrue(flowRes.hasException());
    assertTrue(flowRes.getException() instanceof BusinessException be
        && CommonErrors.RATE_LIMITED.code().equals(be.error().code()));

    Result degradeRes = consumerFallback.handle(invoker, invocation, new DegradeException("slow"));
    assertTrue(degradeRes.hasException());
    assertTrue(degradeRes.getException() instanceof BusinessException be
        && CommonErrors.SERVICE_DEGRADED.code().equals(be.error().code()));

    AlopDubboSentinelFallback providerFallback = new AlopDubboSentinelFallback("provider");
    Result provRes = providerFallback.handle(invoker, invocation, new FlowException("qps"));
    assertTrue(provRes.hasException());
    assertTrue(provRes.getException() instanceof RpcException re
        && re.getMessage().contains(CommonErrors.RATE_LIMITED.code()));

    assertEquals(1.0, registry.counter("alop.sentinel.rpc.blocked",
        "service", "alop-invoice", "side", "consumer", "kind", "flow",
        "resource", SampleEchoRpcService.class.getName() + ":echo").count());
  }

  @Test
  void realDubbo3TripleLoopbackEnforcesStrongTokenAndSentinelRateLimit() throws Exception {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    AlopRpcSecurityContext.configure("alop-rpc-loopback", true, STRONG_TOKEN, Set.of(), registry);
    DubboAdapterGlobalConfig.setConsumerFallback(new AlopDubboSentinelFallback("consumer"));
    DubboAdapterGlobalConfig.setProviderFallback(new AlopDubboSentinelFallback("provider"));

    int port;
    try (ServerSocket ss = new ServerSocket(0)) {
      port = ss.getLocalPort();
    }

    SampleEchoRpcService impl = (tenantId, message) -> new EchoReply(
        tenantId,
        "TRIPLE:" + message,
        RpcContext.getServerAttachment().getAttachment(RpcContextKeys.INTERNAL_TOKEN),
        MDC.get(RpcContextKeys.MDC_TRACE_ID),
        List.of(6002L, 6005L));

    DubboBootstrap bootstrap = DubboBootstrap.newInstance();
    try {
      ApplicationConfig app = new ApplicationConfig("alop-rpc-loopback-test");
      app.setQosEnable(false);
      RegistryConfig noReg = new RegistryConfig(RegistryConfig.NO_AVAILABLE);
      ProtocolConfig tri = new ProtocolConfig("tri", port);
      tri.setHost("127.0.0.1");
      tri.setPreferSerialization("fastjson2,hessian2");

      ServiceConfig<SampleEchoRpcService> service = new ServiceConfig<>();
      service.setInterface(SampleEchoRpcService.class);
      service.setRef(impl);
      service.setRegistry(noReg);
      service.setProtocol(tri);

      bootstrap.application(app).registry(noReg).protocol(tri).service(service).start();

      ReferenceConfig<SampleEchoRpcService> ref = new ReferenceConfig<>();
      ref.setInterface(SampleEchoRpcService.class);
      ref.setUrl("tri://127.0.0.1:" + port + "/" + SampleEchoRpcService.class.getName());
      ref.setRetries(0);
      ref.setTimeout(5000);
      ref.setApplication(app);

      SampleEchoRpcService proxy = ref.get();

      // 1. Valid strong token + tenantId over real Dubbo 3 Triple HTTP/2 wire
      MDC.put(RpcContextKeys.MDC_TRACE_ID, "trace-triple-42");
      EchoReply reply = RpcTenantContext.withTenant(100L, () -> proxy.echo(100L, "ping"));
      assertEquals(100L, reply.tenantId());
      assertEquals("TRIPLE:ping", reply.message());
      assertNull(reply.seenToken(), "x-internal-token must be stripped before provider handler");
      assertEquals("trace-triple-42", reply.seenTraceId());
      assertEquals(List.of(6002L, 6005L), reply.orgIds());

      // 2. Sentinel FlowRule QPS=0 on consumer RPC interface -> blocks with BusinessException(RATE_LIMITED)
      FlowRule blockRule = new FlowRule(SampleEchoRpcService.class.getName());
      blockRule.setGrade(RuleConstant.FLOW_GRADE_QPS);
      blockRule.setCount(0);
      FlowRuleManager.loadRules(List.of(blockRule));

      BusinessException blocked = assertThrows(BusinessException.class,
          () -> RpcTenantContext.withTenant(100L, () -> proxy.echo(100L, "blocked")));
      assertEquals(CommonErrors.RATE_LIMITED.code(), blocked.error().code());
      assertNotNull(registry.find("alop.sentinel.rpc.blocked").counter());
      assertTrue(registry.find("alop.sentinel.rpc.blocked").counter().count() >= 1.0);
    } finally {
      bootstrap.stop();
    }
  }

  private static final class StubInvoker<T> implements Invoker<T> {
    private final Class<T> iface;
    private final java.util.function.Function<org.apache.dubbo.rpc.Invocation, Result> fn;

    StubInvoker(Class<T> iface, java.util.function.Function<org.apache.dubbo.rpc.Invocation, Result> fn) {
      this.iface = iface;
      this.fn = fn;
    }

    @Override public Class<T> getInterface() { return iface; }
    @Override public Result invoke(org.apache.dubbo.rpc.Invocation invocation) throws RpcException { return fn.apply(invocation); }
    @Override public org.apache.dubbo.common.URL getUrl() { return org.apache.dubbo.common.URL.valueOf("tri://127.0.0.1:20800/" + iface.getName()); }
    @Override public boolean isAvailable() { return true; }
    @Override public void destroy() {}
  }
}
