package cc.ivera.alop.invoice.infrastructure.config;

import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.invoice.application.service.InvoiceQuotaReservationPort;
import cc.ivera.alop.invoice.application.service.InvoiceService;
import cc.ivera.alop.invoice.infrastructure.integration.HttpFinanceInvoiceQuotaAdapter;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoCallbackKeyResolver;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoInvoiceProviderAdapter;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoPdfFetcher;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoPdfUrlValidator;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.apache.ibatis.session.SqlSessionFactory;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@MapperScan("cc.ivera.alop.invoice.infrastructure.persistence.mapper")
public class InvoiceServiceConfiguration {

  @Bean
  SnowflakeIdGenerator invoiceIdGenerator(@Value("${alop.invoice.worker-id:26}") long workerId) {
    return new SnowflakeIdGenerator(workerId);
  }

  @Bean
  JdbcAuditLogWriter invoiceAuditLogWriter(SnowflakeIdGenerator ids) {
    return new JdbcAuditLogWriter(ids::nextId);
  }

  @Bean
  JdbcOutboxStore invoiceOutboxStore() {
    return new JdbcOutboxStore();
  }

  @Bean
  NuonuoPdfUrlValidator nuonuoPdfUrlValidator(
      @Value("${alop.invoice.nuonuo.allowed-pdf-hosts:}") String extraAllowedHosts,
      @Value("${alop.invoice.nuonuo.allow-http-test-hosts:false}") boolean allowHttpTestHosts) {
    return new NuonuoPdfUrlValidator(extraAllowedHosts, allowHttpTestHosts);
  }

  @Bean
  NuonuoPdfFetcher nuonuoPdfFetcher(
      NuonuoPdfUrlValidator validator,
      @Value("${alop.invoice.nuonuo.pdf-fetch-timeout:8s}") Duration timeout) {
    return new NuonuoPdfFetcher(validator, timeout);
  }

  @Bean
  NuonuoCallbackKeyResolver nuonuoSecretResolver(
      @Value("${alop.invoice.nuonuo.app-secret:}") String platformAppSecret,
      @Value("${alop.invoice.nuonuo.access-token:}") String defaultAccessToken,
      @Value("${alop.invoice.nuonuo.callback-secret:}") String defaultCallbackSecret) {
    Map<String, String> staticSecrets = new HashMap<>();
    putIfReal(staticSecrets, "secret://platform/nuonuo-app-secret", platformAppSecret);
    putIfReal(staticSecrets, "secret://platform/nuonuo-access-token", defaultAccessToken);
    putIfReal(staticSecrets, "secret://platform/nuonuo-callback-secret", defaultCallbackSecret);
    return secretRef -> {
      if (secretRef == null || secretRef.isBlank()) {
        return Optional.empty();
      }
      String ref = secretRef.trim();
      String direct = staticSecrets.get(ref);
      if (direct != null) {
        return Optional.of(direct);
      }
      String envKey = "ALOP_SECRET_" + ref.replace("secret://", "")
          .replaceAll("[^A-Za-z0-9]", "_")
          .toUpperCase();
      String envVal = System.getenv(envKey);
      if (envVal != null && !envVal.isBlank() && !envVal.startsWith("CHANGE_ME")) {
        return Optional.of(envVal.trim());
      }
      return Optional.empty();
    };
  }

  @Bean
  InvoiceService invoiceService(
      SqlSessionFactory sqlSessionFactory,
      SnowflakeIdGenerator ids,
      JdbcAuditLogWriter invoiceAuditLogWriter,
      JdbcOutboxStore invoiceOutboxStore,
      ObjectProvider<InternalEventContext.Provider> contextProvider,
      NuonuoPdfFetcher nuonuoPdfFetcher,
      NuonuoCallbackKeyResolver nuonuoSecretResolver,
      ObjectProvider<InvoiceQuotaReservationPort> rpcQuotaPortProvider,
      @Value("${alop.invoice.nuonuo.endpoint:https://sdk.nuonuo.com/open/v1/services}") String nuonuoEndpoint,
      @Value("${alop.invoice.nuonuo.app-key:}") String platformAppKey,
      @Value("${alop.invoice.nuonuo.fallback-local-pdf:true}") boolean fallbackLocalPdf,
      @Value("${alop.finance.internal-base-url:}") String financeInternalBaseUrl,
      @Value("${alop.internal.auth-token:}") String internalAuthToken) {
    InvoiceService svc = new InvoiceService(
        sqlSessionFactory,
        ids::nextId,
        Clock.systemUTC(),
        invoiceAuditLogWriter,
        invoiceOutboxStore,
        contextProvider.getIfAvailable());
    NuonuoInvoiceProviderAdapter nuonuoAdapter = new NuonuoInvoiceProviderAdapter(
        nuonuoEndpoint,
        platformAppKey,
        "secret://platform/nuonuo-app-secret",
        svc::findActiveNuonuoConfig,
        nuonuoSecretResolver,
        Clock.systemUTC());
    svc.configureNuonuoIntegration(nuonuoAdapter, nuonuoPdfFetcher, fallbackLocalPdf);
    InvoiceQuotaReservationPort rpcQuotaPort = rpcQuotaPortProvider.getIfAvailable();
    svc.setQuotaReservationPort(
        rpcQuotaPort != null
            ? rpcQuotaPort
            : new HttpFinanceInvoiceQuotaAdapter(financeInternalBaseUrl, internalAuthToken));
    return svc;
  }

  private static void putIfReal(Map<String, String> target, String key, String value) {
    if (value != null && !value.isBlank() && !value.trim().startsWith("CHANGE_ME")) {
      target.put(key, value.trim());
    }
  }
}
