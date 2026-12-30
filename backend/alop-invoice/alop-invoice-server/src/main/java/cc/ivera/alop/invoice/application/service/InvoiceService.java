package cc.ivera.alop.invoice.application.service;

import cc.ivera.alop.framework.audit.AuditLogEntry;
import cc.ivera.alop.framework.audit.JdbcAuditLogWriter;
import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.common.id.SnowflakeIdGenerator;
import cc.ivera.alop.framework.common.messaging.InternalEventContext;
import cc.ivera.alop.framework.datascope.DataScopeContext;
import cc.ivera.alop.framework.datascope.DataScopeContextHolder;
import cc.ivera.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import cc.ivera.alop.framework.outbox.JdbcOutboxStore;
import cc.ivera.alop.framework.outbox.OutboxEvent;
import cc.ivera.alop.invoice.domain.providerconfig.TenantInvoiceProviderConfig;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoPdfFetcher;
import cc.ivera.alop.invoice.infrastructure.integration.nuonuo.NuonuoPdfUrlValidator;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.DeliveryInstructionRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.InvoiceApplicationItemRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.InvoiceApplicationRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.InvoiceItemRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.InvoiceProviderFileRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.InvoiceRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.RedFlushApplicationRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.TenantInvoiceProviderConfigRowEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.mapper.InvoiceMapper;
import cc.ivera.alop.invoice.interfaces.rest.InvoiceCallbackV1Controller;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free, optimistic-CAS MyBatis-Plus + XML Invoice service (INV-001: application -> blue invoice -> red-flush,
 * official Nuonuo PDF/OFD/XML URL sync & proxy download, and transactional Outbox event publishing).
 */
public class InvoiceService {

  public static final String EVENT_APPLICATION_SUBMITTED = "invoice.application.submitted.v1";
  public static final String EVENT_INVOICE_ISSUED = "invoice.invoice.issued.v1";
  public static final String EVENT_INVOICE_RED_FLUSHED = "invoice.invoice.red_flushed.v1";

  public static final String PDF_SOURCE_NUONUO = "NUONUO_OFFICIAL";
  public static final String PDF_SOURCE_LOCAL = "LOCAL_RENDERED";

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier idGenerator;
  private final Clock clock;
  private final JdbcAuditLogWriter auditLogWriter;
  private final JdbcOutboxStore outboxStore;
  private final InternalEventContext.Provider internalContextProvider;

  private volatile InvoiceProviderQueryPort providerQueryPort = InvoiceProviderQueryPort.unknownOnly();
  private volatile NuonuoPdfFetcher nuonuoPdfFetcher =
      new NuonuoPdfFetcher(new NuonuoPdfUrlValidator(), Duration.ofSeconds(6));
  private volatile boolean fallbackLocalPdf = true;
  private volatile InvoiceQuotaReservationPort quotaReservationPort = InvoiceQuotaReservationPort.noop();

  public static final ErrorDefinition INVOICE_NOT_FOUND =
      new ErrorDefinition("INVOICE_RESOURCE_NOT_FOUND", 404, false, "Invoice resource not found");

  public static final ErrorDefinition APPLICATION_NOT_ISSUABLE =
      new ErrorDefinition("INVOICE_APPLICATION_NOT_ISSUABLE", 409, false, "Invoice application is not in SUBMITTED/APPROVED status");

  public static final ErrorDefinition NUONUO_PDF_UNAVAILABLE =
      new ErrorDefinition("NUONUO_PDF_UNAVAILABLE", 502, true, "Official Nuonuo PDF URL is unavailable or expired");

  public static final ErrorDefinition INVOICE_QUOTA_EXCEEDED =
      new ErrorDefinition("INVOICE_QUOTA_EXCEEDED", 409, false, "该收款核销单剩余可开票额度不足，请勿重复开票");

  public static final ErrorDefinition INVOICE_ALLOCATION_NOT_FOUND =
      new ErrorDefinition("INVOICE_ALLOCATION_NOT_FOUND", 404, false, "未找到对应的已核销收款记录");

  public static final ErrorDefinition INVOICE_QUOTA_UNAVAILABLE =
      new ErrorDefinition("INVOICE_QUOTA_UNAVAILABLE", 503, true, "财务开票额度服务暂不可用，请稍后重试");

  public record EmailRecipientCmd(String type, String email, String displayName) {}

  public record ApplicationItemCmd(long allocationId, BigDecimal amount) {}

  public record SubmitApplicationResult(long applicationId, String status, int version) {}

  public record InvoicePdfDocument(String filename, byte[] content, String source, String officialPdfUrl) {
    public InvoicePdfDocument(String filename, byte[] content) {
      this(filename, content, PDF_SOURCE_LOCAL, null);
    }
  }

  public record InvoiceFileLinksView(
      long invoiceId,
      String invoiceNo,
      String provider,
      String providerSerialNo,
      String pdfUrl,
      String ofdUrl,
      String xmlUrl,
      String imgUrls,
      String proxyPdfPath,
      String urlSource,
      LocalDateTime syncedAt) {}

  public record InvoiceApplicationSummary(
      long id, String applicationNo, long customerId, String invoiceType, String title,
      BigDecimal requestedAmount, String status, LocalDateTime submittedAt, int version) {}

  public record InvoiceSummary(
      long id, String invoiceNo, long applicationId, String applicationNo, Long customerId,
      String title, String provider, String invoiceType, String blueOrRed,
      BigDecimal amount, BigDecimal taxAmount, String status, LocalDateTime issuedAt, int version,
      String providerSerialNo, String pdfUrl, String ofdUrl, String xmlUrl, LocalDateTime fileSyncedAt) {}

  public record IssuedBlueInvoiceResult(
      long invoiceId, String invoiceNo, long applicationId, String invoiceType,
      BigDecimal amount, BigDecimal taxAmount, BigDecimal taxRate, String provider, String status) {}

  public record DeliveryInstructionView(
      long instructionId, long tenantId, long invoiceId, long applicationId,
      String deliveryType, String source, String templateCode,
      String status, Instant requestedAt, Instant sentAt, int version) {}

  public record DeliveryInstructionDetail(
      DeliveryInstructionView instruction, String invoiceNo, Long pdfFileId, Long ofdFileId,
      List<EmailRecipientCmd> recipients) {}

  private static final SnowflakeIdGenerator DEFAULT_IDS = new SnowflakeIdGenerator(26);

  public InvoiceService(DataSource dataSource) {
    this(dataSource, DEFAULT_IDS::nextId, Clock.systemUTC());
  }

  public InvoiceService(DataSource dataSource, LongSupplier idGenerator, Clock clock) {
    this(dataSource, idGenerator, clock, null);
  }

  public InvoiceService(
      DataSource dataSource, LongSupplier idGenerator, Clock clock, JdbcAuditLogWriter auditLogWriter) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(InvoiceMapper.class),
        List.of("mapper/InvoiceMapper.xml")), idGenerator, clock, auditLogWriter, null, null);
  }

  public InvoiceService(
      DataSource dataSource, LongSupplier idGenerator, Clock clock,
      JdbcAuditLogWriter auditLogWriter, JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(InvoiceMapper.class),
        List.of("mapper/InvoiceMapper.xml")), idGenerator, clock, auditLogWriter, outboxStore, internalContextProvider);
  }

  public InvoiceService(
      SqlSessionFactory sqlSessionFactory, LongSupplier idGenerator, Clock clock, JdbcAuditLogWriter auditLogWriter) {
    this(sqlSessionFactory, idGenerator, clock, auditLogWriter, null, null);
  }

  public InvoiceService(
      SqlSessionFactory sqlSessionFactory,
      LongSupplier idGenerator,
      Clock clock,
      JdbcAuditLogWriter auditLogWriter,
      JdbcOutboxStore outboxStore,
      InternalEventContext.Provider internalContextProvider) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.idGenerator = Objects.requireNonNull(idGenerator, "idGenerator must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
    this.auditLogWriter = auditLogWriter;
    this.outboxStore = outboxStore;
    this.internalContextProvider = internalContextProvider;
  }

  public void configureNuonuoIntegration(
      InvoiceProviderQueryPort providerQueryPort,
      NuonuoPdfFetcher nuonuoPdfFetcher,
      boolean fallbackLocalPdf) {
    if (providerQueryPort != null) {
      this.providerQueryPort = providerQueryPort;
    }
    if (nuonuoPdfFetcher != null) {
      this.nuonuoPdfFetcher = nuonuoPdfFetcher;
    }
    this.fallbackLocalPdf = fallbackLocalPdf;
  }

  public void setQuotaReservationPort(InvoiceQuotaReservationPort quotaReservationPort) {
    this.quotaReservationPort = quotaReservationPort == null
        ? InvoiceQuotaReservationPort.noop()
        : quotaReservationPort;
  }

  public Optional<TenantInvoiceProviderConfig> findActiveNuonuoConfig(long tenantId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      TenantInvoiceProviderConfigRowEntity r = session.getMapper(InvoiceMapper.class)
          .findActiveProviderConfig(tenantId, TenantInvoiceProviderConfig.PROVIDER_NUONUO);
      if (r == null) {
        return Optional.empty();
      }
      return Optional.of(new TenantInvoiceProviderConfig(
          r.getId(),
          r.getTenantId(),
          r.getProviderCode(),
          r.getAuthMode(),
          r.getSalerTaxNum(),
          r.getSalerName(),
          r.getAppKey(),
          r.getCredentialRef(),
          r.getTokenRef(),
          r.getCallbackSecretRef(),
          r.getDefaultClerk(),
          r.getStatus(),
          toInstant(r.getEffectiveFrom()),
          toInstant(r.getEffectiveTo())));
    } catch (RuntimeException ex) {
      return Optional.empty();
    }
  }

  public Optional<InvoiceCallbackV1Controller.InvoiceCallbackBinding> lookupNuonuoCallbackBinding(String orderNo) {
    if (orderNo == null || orderNo.isBlank()) {
      return Optional.empty();
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      InvoiceMapper mapper = session.getMapper(InvoiceMapper.class);
      InvoiceApplicationRowEntity app = mapper.findApplicationByOrderNo(orderNo.trim());
      if (app == null || app.getTenantId() == null) {
        return Optional.empty();
      }
      long tenantId = app.getTenantId();
      TenantInvoiceProviderConfigRowEntity cfg =
          mapper.findActiveProviderConfig(tenantId, TenantInvoiceProviderConfig.PROVIDER_NUONUO);
      if (cfg != null) {
        return Optional.of(new InvoiceCallbackV1Controller.InvoiceCallbackBinding(
            tenantId, cfg.getAuthMode(), cfg.getSalerTaxNum(), cfg.getCallbackSecretRef()));
      }
      return Optional.of(new InvoiceCallbackV1Controller.InvoiceCallbackBinding(
          tenantId, TenantInvoiceProviderConfig.AUTH_ISV_OAUTH, null, null));
    } catch (RuntimeException ex) {
      return Optional.empty();
    }
  }

  public InvoiceCallbackV1Controller.CallbackResult handleVerifiedNuonuoCallback(
      InvoiceCallbackV1Controller.InvoiceCallbackBinding binding, JsonNode payload) {
    String orderNo = payload.path("orderNo").asText("").trim();
    String serialNo = firstNonBlank(payload, "serialNo", "invoiceSerialNum");
    String pdfUrl = firstNonBlank(payload, "pdfUrl", "c_url", "invoicePdfUrl");
    String ofdUrl = firstNonBlank(payload, "ofdUrl", "invoiceOfdUrl");
    String xmlUrl = firstNonBlank(payload, "xmlUrl", "invoiceXmlUrl");
    String imgUrls = firstNonBlank(payload, "imgUrls", "pictureUrl");
    try {
      syncNuonuoFileUrlsByCallback(binding.tenantId(), orderNo, serialNo, pdfUrl, ofdUrl, xmlUrl, imgUrls);
      return new InvoiceCallbackV1Controller.CallbackResult("200", "accepted", binding.tenantId(), "SYNCED");
    } catch (SQLException | RuntimeException ex) {
      return new InvoiceCallbackV1Controller.CallbackResult("200", "accepted_pending_sync", binding.tenantId(), "ACCEPTED");
    }
  }

  public boolean syncNuonuoFileUrlsByCallback(
      long tenantId, String orderNo, String serialNo,
      String pdfUrl, String ofdUrl, String xmlUrl, String imgUrls) throws SQLException {
    NuonuoPdfUrlValidator validator = nuonuoPdfFetcher.validator();
    String cleanPdf = validator.sanitizeOrNull(pdfUrl);
    String cleanOfd = validator.sanitizeOrNull(ofdUrl);
    String cleanXml = validator.sanitizeOrNull(xmlUrl);
    String cleanImg = sanitizeImgUrls(validator, imgUrls);
    if (cleanPdf == null && cleanOfd == null && cleanXml == null && cleanImg == null) {
      return false;
    }
    LocalDateTime nowUtc = toUtc(clock.instant());
    return inLocalTransaction((mapper, conn) -> {
      InvoiceRowEntity inv = mapper.findInvoiceByOrderNoOrSerial(tenantId, orderNo, serialNo);
      if (inv == null) {
        return false;
      }
      upsertProviderFileTx(
          mapper, tenantId, inv.getId(), TenantInvoiceProviderConfig.PROVIDER_NUONUO,
          serialNo != null ? serialNo : inv.getProviderInvoiceId(),
          cleanPdf, cleanOfd, cleanXml, cleanImg, "CALLBACK", nowUtc);
      return true;
    });
  }

  public InvoiceFileLinksView getInvoiceDownloadLinksForAdmin(long tenantId, long invoiceId) throws SQLException {
    InvoiceRowEntity row;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      row = session.getMapper(InvoiceMapper.class).findInvoiceById(tenantId, invoiceId);
    }
    if (row == null) {
      throw new BusinessException(INVOICE_NOT_FOUND);
    }
    row = refreshNuonuoUrlsIfMissingBestEffort(tenantId, row);
    return toFileLinksView(row, "/api/admin/v1/invoices/" + row.getId() + "/pdf");
  }

  public InvoiceFileLinksView getInvoiceDownloadLinksForCustomer(
      long tenantId, long customerId, long invoiceId) throws SQLException {
    InvoiceRowEntity row;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      row = session.getMapper(InvoiceMapper.class).findCustomerInvoiceById(tenantId, invoiceId, customerId);
    }
    if (row == null) {
      throw new BusinessException(INVOICE_NOT_FOUND);
    }
    row = refreshNuonuoUrlsIfMissingBestEffort(tenantId, row);
    return toFileLinksView(row, "/api/app/v1/invoices/" + row.getId() + "/pdf");
  }

  public InvoiceFileLinksView syncNuonuoFileUrls(
      long tenantId,
      long invoiceId,
      String overrideSerialNo,
      String overridePdfUrl,
      String overrideOfdUrl,
      String overrideXmlUrl,
      String overrideImgUrls) throws SQLException {
    InvoiceRowEntity existing;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      existing = session.getMapper(InvoiceMapper.class).findInvoiceById(tenantId, invoiceId);
    }
    if (existing == null) {
      throw new BusinessException(INVOICE_NOT_FOUND);
    }

    NuonuoPdfUrlValidator validator = nuonuoPdfFetcher.validator();
    boolean hasManualOverride = hasText(overridePdfUrl) || hasText(overrideOfdUrl)
        || hasText(overrideXmlUrl) || hasText(overrideImgUrls);

    String resolvedSerial = hasText(overrideSerialNo)
        ? overrideSerialNo.trim()
        : firstNonBlankString(existing.getProviderSerialNo(), existing.getProviderInvoiceId());
    String resolvedPdf;
    String resolvedOfd;
    String resolvedXml;
    String resolvedImg;
    String source;

    if (hasManualOverride) {
      resolvedPdf = hasText(overridePdfUrl) ? validator.requireAllowed(overridePdfUrl, "pdfUrl") : null;
      resolvedOfd = hasText(overrideOfdUrl) ? validator.requireAllowed(overrideOfdUrl, "ofdUrl") : null;
      resolvedXml = hasText(overrideXmlUrl) ? validator.requireAllowed(overrideXmlUrl, "xmlUrl") : null;
      resolvedImg = hasText(overrideImgUrls) ? sanitizeImgUrls(validator, overrideImgUrls) : null;
      source = "SYNC_OVERRIDE";
    } else {
      if (!hasText(resolvedSerial)) {
        throw new BusinessException(NUONUO_PDF_UNAVAILABLE);
      }
      InvoiceProviderQueryPort.InvoiceQueryOutcome outcome =
          providerQueryPort.queryInvoiceIssue(tenantId, resolvedSerial);
      if (outcome == null || (!hasText(outcome.pdfUrl()) && !hasText(outcome.ofdUrl()) && !hasText(outcome.xmlUrl()))) {
        throw new BusinessException(NUONUO_PDF_UNAVAILABLE);
      }
      resolvedPdf = validator.sanitizeOrNull(outcome.pdfUrl());
      resolvedOfd = validator.sanitizeOrNull(outcome.ofdUrl());
      resolvedXml = validator.sanitizeOrNull(outcome.xmlUrl());
      resolvedImg = sanitizeImgUrls(validator, outcome.imgUrls());
      if (resolvedPdf == null && resolvedOfd == null && resolvedXml == null) {
        throw new BusinessException(NUONUO_PDF_UNAVAILABLE);
      }
      if (hasText(outcome.providerInvoiceId())) {
        resolvedSerial = outcome.providerInvoiceId().trim();
      }
      source = "QUERY_API";
    }

    LocalDateTime nowUtc = toUtc(clock.instant());
    String finalSerial = resolvedSerial;
    String finalPdf = resolvedPdf;
    String finalOfd = resolvedOfd;
    String finalXml = resolvedXml;
    String finalImg = resolvedImg;
    String finalSource = source;
    inLocalTransaction((mapper, conn) -> {
      upsertProviderFileTx(
          mapper, tenantId, invoiceId, TenantInvoiceProviderConfig.PROVIDER_NUONUO,
          finalSerial, finalPdf, finalOfd, finalXml, finalImg, finalSource, nowUtc);
      return null;
    });

    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      InvoiceRowEntity refreshed = session.getMapper(InvoiceMapper.class).findInvoiceById(tenantId, invoiceId);
      return toFileLinksView(refreshed, "/api/admin/v1/invoices/" + invoiceId + "/pdf");
    }
  }

  public long createApplication(
      long tenantId, String applicationNo, long customerId, String invoiceType,
      String title, BigDecimal requestedAmount) throws SQLException {
    return createApplicationWithItems(
        tenantId, applicationNo, customerId, invoiceType, title, requestedAmount, customerId, List.of());
  }

  public long createApplicationWithItems(
      long tenantId, String applicationNo, long customerId, String invoiceType,
      String title, BigDecimal requestedAmount, long submittedBy, List<ApplicationItemCmd> items) throws SQLException {
    if (applicationNo == null || applicationNo.isBlank()) {
      throw new IllegalArgumentException("applicationNo is required");
    }
    if (title == null || title.isBlank()) {
      throw new IllegalArgumentException("title is required");
    }
    BigDecimal resolvedAmount = requestedAmount == null
        ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
        : requestedAmount.setScale(2, RoundingMode.HALF_UP);
    if (resolvedAmount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new IllegalArgumentException("requestedAmount must be positive");
    }
    String cleanType = (invoiceType == null || invoiceType.isBlank())
        ? "VAT_NORMAL" : invoiceType.trim().toUpperCase(Locale.ROOT);
    long id = idGenerator.getAsLong();
    LocalDateTime nowUtc = toUtc(clock.instant());
    Long preReserveAllocationId = null;
    if (items != null) {
      for (ApplicationItemCmd item : items) {
        if (item != null && item.allocationId() > 0 && item.amount() != null
            && item.amount().compareTo(BigDecimal.ZERO) > 0) {
          preReserveAllocationId = item.allocationId();
          break;
        }
      }
    }
    if (preReserveAllocationId != null) {
      quotaReservationPort.reserveQuota(tenantId, id, preReserveAllocationId, resolvedAmount);
    }
    try {
      return inLocalTransaction((mapper, conn) -> {
        mapper.insertApplication(
            id, tenantId, applicationNo.trim(), customerId, cleanType,
            title.trim(), resolvedAmount, submittedBy, nowUtc);
        Long primaryAllocationId = null;
        if (items != null) {
          for (ApplicationItemCmd item : items) {
            if (item != null && item.allocationId() > 0 && item.amount() != null
                && item.amount().compareTo(BigDecimal.ZERO) > 0) {
              if (primaryAllocationId == null) {
                primaryAllocationId = item.allocationId();
              }
              mapper.insertApplicationItem(
                  idGenerator.getAsLong(), tenantId, id, item.allocationId(),
                  item.amount().setScale(2, RoundingMode.HALF_UP));
            }
          }
        }
        if (primaryAllocationId != null) {
          enqueueEventIfConfigured(
              conn, tenantId, "InvoiceApplication", Long.toString(id), 0L,
              EVENT_APPLICATION_SUBMITTED,
              "{\"applicationId\":" + id
                  + ",\"applicationNo\":\"" + safeJson(applicationNo.trim()) + "\""
                  + ",\"customerId\":" + customerId
                  + ",\"allocationId\":" + primaryAllocationId
                  + ",\"requestedAmount\":\"" + resolvedAmount.toPlainString() + "\"}");
        }
        return id;
      });
    } catch (SQLException | RuntimeException ex) {
      if (preReserveAllocationId != null) {
        quotaReservationPort.releaseQuotaBestEffort(tenantId, id);
      }
      throw ex;
    }
  }

  public List<InvoiceApplicationSummary> listApplications(long tenantId, String status, int limit) {
    int safeLimit = Math.max(1, Math.min(limit, 200));
    String cleanStatus = (status == null || status.isBlank()) ? null : status.trim().toUpperCase(Locale.ROOT);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(InvoiceMapper.class).listApplications(tenantId, cleanStatus, safeLimit).stream()
          .map(InvoiceService::mapApplicationSummary)
          .toList();
    }
  }

  public List<InvoiceApplicationSummary> listCustomerApplications(long tenantId, long customerId, int limit) {
    int safeLimit = Math.max(1, Math.min(limit, 100));
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(InvoiceMapper.class).listCustomerApplications(tenantId, customerId, safeLimit).stream()
          .map(InvoiceService::mapApplicationSummary)
          .toList();
    }
  }

  public List<InvoiceSummary> listInvoices(long tenantId, String status, int limit) {
    int safeLimit = Math.max(1, Math.min(limit, 200));
    String cleanStatus = (status == null || status.isBlank()) ? null : status.trim().toUpperCase(Locale.ROOT);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(InvoiceMapper.class).listInvoices(tenantId, cleanStatus, safeLimit).stream()
          .map(InvoiceService::mapInvoiceSummary)
          .toList();
    }
  }

  public InvoicePdfDocument renderInvoicePdfForAdmin(long tenantId, long invoiceId) {
    InvoiceRowEntity row;
    List<InvoicePdfGenerator.PdfLineItem> pdfItems;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      InvoiceMapper mapper = session.getMapper(InvoiceMapper.class);
      row = mapper.findInvoiceById(tenantId, invoiceId);
      if (row == null) {
        throw new BusinessException(INVOICE_NOT_FOUND);
      }
      pdfItems = loadPdfItemsBestEffort(mapper, tenantId, invoiceId);
    }
    return resolvePdfDocument(tenantId, row, pdfItems);
  }

  public InvoicePdfDocument renderInvoicePdfForCustomer(long tenantId, long customerId, long invoiceId) {
    InvoiceRowEntity row;
    List<InvoicePdfGenerator.PdfLineItem> pdfItems;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      InvoiceMapper mapper = session.getMapper(InvoiceMapper.class);
      row = mapper.findCustomerInvoiceById(tenantId, invoiceId, customerId);
      if (row == null) {
        throw new BusinessException(INVOICE_NOT_FOUND);
      }
      pdfItems = loadPdfItemsBestEffort(mapper, tenantId, invoiceId);
    }
    return resolvePdfDocument(tenantId, row, pdfItems);
  }

  private InvoicePdfDocument resolvePdfDocument(
      long tenantId, InvoiceRowEntity row, List<InvoicePdfGenerator.PdfLineItem> pdfItems) {
    String filename = safePdfFilename(row);
    InvoiceRowEntity current = refreshNuonuoUrlsIfMissingBestEffort(tenantId, row);
    String officialUrl = current.getPdfUrl();

    if (hasText(officialUrl)) {
      NuonuoPdfFetcher.FetchResult fetched = nuonuoPdfFetcher.fetchPdf(officialUrl);
      if (fetched.isOk()) {
        return new InvoicePdfDocument(filename, fetched.content(), PDF_SOURCE_NUONUO, officialUrl);
      }
      // Nuonuo pdfUrl may expire: auto-refresh once via nuonuo.OpeMplatform.queryInvoiceResult and retry.
      if (fetched.status() == NuonuoPdfFetcher.FetchOutcomeStatus.EXPIRED_OR_NOT_FOUND) {
        String refreshedUrl = forceRefreshNuonuoUrlBestEffort(tenantId, current);
        if (hasText(refreshedUrl) && !refreshedUrl.equals(officialUrl)) {
          NuonuoPdfFetcher.FetchResult retried = nuonuoPdfFetcher.fetchPdf(refreshedUrl);
          if (retried.isOk()) {
            return new InvoicePdfDocument(filename, retried.content(), PDF_SOURCE_NUONUO, refreshedUrl);
          }
        }
      }
    }

    if (!fallbackLocalPdf) {
      throw new BusinessException(NUONUO_PDF_UNAVAILABLE);
    }
    InvoicePdfGenerator.InvoicePdfData data = new InvoicePdfGenerator.InvoicePdfData(
        current.getId(),
        current.getInvoiceNo(),
        current.getApplicationNo(),
        current.getCustomerId(),
        current.getTitle(),
        current.getInvoiceType(),
        current.getBlueOrRed(),
        current.getStatus(),
        current.getProvider(),
        current.getAmount(),
        current.getTaxAmount(),
        current.getIssuedAt(),
        pdfItems);
    return new InvoicePdfDocument(filename, InvoicePdfGenerator.generate(data), PDF_SOURCE_LOCAL, officialUrl);
  }

  private InvoiceRowEntity refreshNuonuoUrlsIfMissingBestEffort(long tenantId, InvoiceRowEntity row) {
    if (hasText(row.getPdfUrl())) {
      return row;
    }
    String refreshedUrl = forceRefreshNuonuoUrlBestEffort(tenantId, row);
    if (hasText(refreshedUrl)) {
      try (SqlSession session = sqlSessionFactory.openSession(true)) {
        InvoiceRowEntity updated = session.getMapper(InvoiceMapper.class).findInvoiceById(tenantId, row.getId());
        if (updated != null) {
          return updated;
        }
      } catch (RuntimeException ignored) {
      }
    }
    return row;
  }

  private String forceRefreshNuonuoUrlBestEffort(long tenantId, InvoiceRowEntity row) {
    String serialNo = firstNonBlankString(row.getProviderSerialNo(), row.getProviderInvoiceId());
    if (!hasText(serialNo)) {
      return null;
    }
    try {
      InvoiceProviderQueryPort.InvoiceQueryOutcome outcome =
          providerQueryPort.queryInvoiceIssue(tenantId, serialNo.trim());
      if (outcome == null) {
        return null;
      }
      NuonuoPdfUrlValidator validator = nuonuoPdfFetcher.validator();
      String cleanPdf = validator.sanitizeOrNull(outcome.pdfUrl());
      String cleanOfd = validator.sanitizeOrNull(outcome.ofdUrl());
      String cleanXml = validator.sanitizeOrNull(outcome.xmlUrl());
      String cleanImg = sanitizeImgUrls(validator, outcome.imgUrls());
      if (cleanPdf == null && cleanOfd == null && cleanXml == null) {
        return null;
      }
      LocalDateTime nowUtc = toUtc(clock.instant());
      inLocalTransaction((mapper, conn) -> {
        upsertProviderFileTx(
            mapper, tenantId, row.getId(), TenantInvoiceProviderConfig.PROVIDER_NUONUO,
            hasText(outcome.providerInvoiceId()) ? outcome.providerInvoiceId().trim() : serialNo.trim(),
            cleanPdf, cleanOfd, cleanXml, cleanImg, "QUERY_API", nowUtc);
        return null;
      });
      return cleanPdf;
    } catch (SQLException | RuntimeException ignored) {
      return null;
    }
  }

  private void upsertProviderFileTx(
      InvoiceMapper mapper,
      long tenantId,
      long invoiceId,
      String provider,
      String serialNo,
      String pdfUrl,
      String ofdUrl,
      String xmlUrl,
      String imgUrls,
      String urlSource,
      LocalDateTime syncedAt) {
    InvoiceProviderFileRowEntity existing = mapper.findProviderFileByInvoiceId(tenantId, invoiceId);
    if (existing == null) {
      try {
        mapper.insertProviderFile(
            idGenerator.getAsLong(), tenantId, invoiceId, provider, serialNo,
            pdfUrl, ofdUrl, xmlUrl, imgUrls, urlSource, syncedAt);
      } catch (RuntimeException dupEx) {
        if (isDuplicateKey(dupEx)) {
          mapper.updateProviderFile(
              tenantId, invoiceId, provider, serialNo,
              pdfUrl, ofdUrl, xmlUrl, imgUrls, urlSource, syncedAt);
        } else {
          throw dupEx;
        }
      }
    } else {
      mapper.updateProviderFile(
          tenantId, invoiceId, provider, serialNo,
          pdfUrl, ofdUrl, xmlUrl, imgUrls, urlSource, syncedAt);
    }
  }

  private static List<InvoicePdfGenerator.PdfLineItem> loadPdfItemsBestEffort(
      InvoiceMapper mapper, long tenantId, long invoiceId) {
    try {
      List<InvoiceItemRowEntity> rows = mapper.listInvoiceItems(tenantId, invoiceId);
      if (rows != null && !rows.isEmpty()) {
        return rows.stream()
            .map(i -> new InvoicePdfGenerator.PdfLineItem(
                i.getItemName(), i.getTaxRate(), i.getAmount(), i.getTaxAmount()))
            .toList();
      }
    } catch (RuntimeException ignored) {
    }
    return List.of();
  }

  private static String safePdfFilename(InvoiceRowEntity row) {
    String safeName = (row.getInvoiceNo() == null || row.getInvoiceNo().isBlank())
        ? ("invoice-" + row.getId())
        : row.getInvoiceNo().replaceAll("[^A-Za-z0-9._-]", "_");
    return safeName + ".pdf";
  }

  private static InvoiceFileLinksView toFileLinksView(InvoiceRowEntity r, String proxyPdfPath) {
    return new InvoiceFileLinksView(
        r.getId(),
        r.getInvoiceNo(),
        r.getProvider(),
        firstNonBlankString(r.getProviderSerialNo(), r.getProviderInvoiceId()),
        r.getPdfUrl(),
        r.getOfdUrl(),
        r.getXmlUrl(),
        r.getImgUrls(),
        proxyPdfPath,
        r.getUrlSource(),
        r.getFileSyncedAt());
  }

  public IssuedBlueInvoiceResult issueBlueInvoiceFromApplication(
      long tenantId, long applicationId, Integer expectedVersion,
      String invoiceNo, String provider, BigDecimal taxRateOverride, long operatorId) throws SQLException {
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    return inLocalTransaction((mapper, conn) -> {
      InvoiceApplicationRowEntity app = mapper.findApplicationById(tenantId, applicationId);
      if (app == null) {
        throw new BusinessException(INVOICE_NOT_FOUND);
      }
      if (!"SUBMITTED".equals(app.getStatus()) && !"APPROVED".equals(app.getStatus())) {
        throw new BusinessException(APPLICATION_NOT_ISSUABLE);
      }
      int currentVersion = app.getVersion() == null ? 0 : app.getVersion();
      int matchVersion = expectedVersion != null ? expectedVersion : currentVersion;
      if (mapper.issueApplicationCas(tenantId, applicationId, matchVersion) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      long invoiceId = idGenerator.getAsLong();
      String resolvedInvoiceNo = (invoiceNo != null && !invoiceNo.isBlank())
          ? invoiceNo.trim() : "INV-" + invoiceId;
      String resolvedProvider = (provider != null && !provider.isBlank())
          ? provider.trim().toUpperCase(Locale.ROOT) : "NUONUO";
      BigDecimal amount = app.getRequestedAmount() == null
          ? BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP)
          : app.getRequestedAmount().setScale(2, RoundingMode.HALF_UP);
      BigDecimal resolvedRate = resolveTaxRate(app.getInvoiceType(), taxRateOverride);
      BigDecimal divisor = BigDecimal.ONE.add(resolvedRate);
      BigDecimal taxAmount = resolvedRate.compareTo(BigDecimal.ZERO) > 0
          ? amount.multiply(resolvedRate).divide(divisor, 2, RoundingMode.HALF_UP)
          : BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
      mapper.insertBlueInvoice(
          invoiceId, tenantId, resolvedInvoiceNo, applicationId,
          resolvedProvider, app.getInvoiceType(), amount, taxAmount, operatorId, nowUtc);
      mapper.insertInvoiceItem(
          idGenerator.getAsLong(), tenantId, invoiceId,
          "不动产经营租赁及配套服务费", resolvedRate, amount, taxAmount);
      if (auditLogWriter != null) {
        auditLogWriter.append(conn, AuditLogEntry.simple(
            tenantId, operatorId, "INVOICE", invoiceId, "INVOICE_ISSUED",
            "{\"appStatus\":\"" + safeJson(app.getStatus()) + "\",\"version\":" + matchVersion + "}",
            "{\"invoiceNo\":\"" + safeJson(resolvedInvoiceNo) + "\",\"applicationId\":" + applicationId
                + ",\"amount\":\"" + amount.toPlainString() + "\",\"taxAmount\":\"" + taxAmount.toPlainString() + "\"}",
            null, null, now));
      }
      Long primaryAllocationId = resolvePrimaryAllocationIdBestEffort(mapper, tenantId, applicationId);
      long customerId = app.getCustomerId() == null ? 0L : app.getCustomerId();
      enqueueEventIfConfigured(
          conn, tenantId, "Invoice", Long.toString(invoiceId), 0L,
          EVENT_INVOICE_ISSUED,
          "{\"invoiceId\":" + invoiceId
              + ",\"invoiceNo\":\"" + safeJson(resolvedInvoiceNo) + "\""
              + ",\"applicationId\":" + applicationId
              + ",\"customerId\":" + customerId
              + ",\"invoiceType\":\"" + safeJson(app.getInvoiceType()) + "\""
              + ",\"amount\":\"" + amount.toPlainString() + "\""
              + ",\"taxAmount\":\"" + taxAmount.toPlainString() + "\""
              + ",\"provider\":\"" + safeJson(resolvedProvider) + "\""
              + ",\"allocationId\":" + (primaryAllocationId == null ? "null" : primaryAllocationId) + "}");
      return new IssuedBlueInvoiceResult(
          invoiceId, resolvedInvoiceNo, applicationId, app.getInvoiceType(),
          amount, taxAmount, resolvedRate, resolvedProvider, "ISSUED");
    });
  }

  public long issueBlueInvoice(
      long tenantId, long applicationId, int expectedAppVersion,
      String invoiceNo, String provider, String invoiceType, BigDecimal amount, BigDecimal taxAmount)
      throws SQLException {
    long invoiceId = idGenerator.getAsLong();
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    return inLocalTransaction((mapper, conn) -> {
      InvoiceApplicationRowEntity app = mapper.findApplicationById(tenantId, applicationId);
      if (mapper.issueApplicationCas(tenantId, applicationId, expectedAppVersion) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      mapper.insertBlueInvoice(
          invoiceId, tenantId, invoiceNo, applicationId, provider, invoiceType, amount, taxAmount, null, nowUtc);
      if (auditLogWriter != null) {
        auditLogWriter.append(conn, AuditLogEntry.simple(
            tenantId, 0L, "INVOICE", invoiceId, "INVOICE_ISSUED",
            null,
            "{\"invoiceNo\":\"" + safeJson(invoiceNo) + "\",\"applicationId\":" + applicationId
                + ",\"amount\":\"" + amount.toPlainString() + "\",\"taxAmount\":\"" + taxAmount.toPlainString() + "\"}",
            null, null, now));
      }
      Long primaryAllocationId = resolvePrimaryAllocationIdBestEffort(mapper, tenantId, applicationId);
      long customerId = (app != null && app.getCustomerId() != null) ? app.getCustomerId() : 0L;
      enqueueEventIfConfigured(
          conn, tenantId, "Invoice", Long.toString(invoiceId), 0L,
          EVENT_INVOICE_ISSUED,
          "{\"invoiceId\":" + invoiceId
              + ",\"invoiceNo\":\"" + safeJson(invoiceNo) + "\""
              + ",\"applicationId\":" + applicationId
              + ",\"customerId\":" + customerId
              + ",\"invoiceType\":\"" + safeJson(invoiceType) + "\""
              + ",\"amount\":\"" + amount.toPlainString() + "\""
              + ",\"taxAmount\":\"" + taxAmount.toPlainString() + "\""
              + ",\"provider\":\"" + safeJson(provider) + "\""
              + ",\"allocationId\":" + (primaryAllocationId == null ? "null" : primaryAllocationId) + "}");
      return invoiceId;
    });
  }

  public long redFlushInvoice(long tenantId, long originalInvoiceId, int expectedVersion, String redInvoiceNo)
      throws SQLException {
    long redId = idGenerator.getAsLong();
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    return inLocalTransaction((mapper, conn) -> {
      InvoiceRowEntity existing = mapper.findInvoiceById(tenantId, originalInvoiceId);
      if (mapper.redFlushInvoiceCas(tenantId, originalInvoiceId, expectedVersion, nowUtc) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      mapper.insertInvoiceRelation(idGenerator.getAsLong(), tenantId, originalInvoiceId, redId);
      if (auditLogWriter != null) {
        auditLogWriter.append(conn, AuditLogEntry.simple(
            tenantId, 0L, "INVOICE", originalInvoiceId, "INVOICE_RED_FLUSHED",
            "{\"status\":\"ISSUED\",\"version\":" + expectedVersion + "}",
            "{\"status\":\"RED_FLUSHED\",\"redInvoiceId\":" + redId
                + ",\"redInvoiceNo\":\"" + safeJson(redInvoiceNo) + "\"}",
            null, null, now));
      }
      long appId = (existing != null && existing.getApplicationId() != null) ? existing.getApplicationId() : 0L;
      long custId = (existing != null && existing.getCustomerId() != null) ? existing.getCustomerId() : 0L;
      String invNo = existing != null ? existing.getInvoiceNo() : "";
      BigDecimal amt = (existing != null && existing.getAmount() != null) ? existing.getAmount() : BigDecimal.ZERO;
      Long primaryAllocationId = appId > 0 ? resolvePrimaryAllocationIdBestEffort(mapper, tenantId, appId) : null;
      enqueueEventIfConfigured(
          conn, tenantId, "Invoice", Long.toString(originalInvoiceId), expectedVersion + 1L,
          EVENT_INVOICE_RED_FLUSHED,
          "{\"invoiceId\":" + originalInvoiceId
              + ",\"redInvoiceId\":" + redId
              + ",\"redInvoiceNo\":\"" + safeJson(redInvoiceNo) + "\""
              + ",\"invoiceNo\":\"" + safeJson(invNo) + "\""
              + ",\"applicationId\":" + appId
              + ",\"customerId\":" + custId
              + ",\"amount\":\"" + amt.toPlainString() + "\""
              + ",\"allocationId\":" + (primaryAllocationId == null ? "null" : primaryAllocationId) + "}");
      return redId;
    });
  }

  public String findInvoiceStatus(long tenantId, long invoiceId) throws SQLException {
    ScopeFilter scope = resolveScope(tenantId);
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(InvoiceMapper.class)
          .findInvoiceStatusScoped(tenantId, invoiceId, scope.mode(), scope.userId());
    }
  }

  public SubmitApplicationResult submitApplication(
      long tenantId, long applicationId, long operatorId, Integer expectedVersion) throws SQLException {
    LocalDateTime now = toUtc(clock.instant());
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      InvoiceMapper mapper = session.getMapper(InvoiceMapper.class);
      InvoiceApplicationRowEntity row = mapper.findApplicationStatusAndVersion(tenantId, applicationId);
      if (row == null) {
        throw new BusinessException(INVOICE_NOT_FOUND);
      }
      String status = row.getStatus();
      int version = row.getVersion() == null ? 0 : row.getVersion();
      if ("SUBMITTED".equals(status)) {
        return new SubmitApplicationResult(applicationId, "SUBMITTED", version);
      }
      if (!"DRAFT".equals(status)) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      int matchVersion = expectedVersion != null ? expectedVersion : version;
      if (mapper.submitApplicationCas(tenantId, applicationId, operatorId, matchVersion, now) != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return new SubmitApplicationResult(applicationId, "SUBMITTED", matchVersion + 1);
    }
  }

  public DeliveryInstructionView createEmailDelivery(
      long tenantId, long invoiceId, List<EmailRecipientCmd> recipients,
      String templateCode, Long parentInstructionId, long requestedBy) throws SQLException {
    if (recipients == null || recipients.isEmpty()) {
      throw new IllegalArgumentException("recipients must not be empty");
    }
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    long instructionId = idGenerator.getAsLong();
    String resolvedTemplate = (templateCode == null || templateCode.isBlank()) ? "INVOICE_EMAIL_DEFAULT" : templateCode.trim();
    String recipientHash = sha256Hex(recipients.stream()
        .map(r -> (r.type() == null ? "TO" : r.type().trim().toUpperCase(Locale.ROOT)) + ":" + r.email().trim().toLowerCase(Locale.ROOT))
        .sorted()
        .collect(Collectors.joining(",")));
    ScopeFilter scope = resolveScope(tenantId);

    return inLocalTransaction((mapper, conn) -> {
      InvoiceRowEntity inv = mapper.findInvoiceAppAndNoScoped(tenantId, invoiceId, scope.mode(), scope.userId());
      if (inv == null) {
        throw new BusinessException(INVOICE_NOT_FOUND);
      }
      long applicationId = inv.getApplicationId();
      String invoiceNo = inv.getInvoiceNo();
      String deliveryType = parentInstructionId != null ? "MANUAL_RESEND" : "MANUAL_SEND";
      mapper.insertDeliveryInstruction(
          instructionId, tenantId, invoiceId, applicationId, deliveryType,
          parentInstructionId, resolvedTemplate, "Invoice " + invoiceNo, recipientHash, requestedBy, nowUtc);
      for (EmailRecipientCmd rec : recipients) {
        String cleanEmail = rec.email().trim();
        mapper.insertDeliveryRecipient(
            idGenerator.getAsLong(), tenantId, instructionId,
            rec.type() == null ? "TO" : rec.type().trim().toUpperCase(Locale.ROOT),
            cleanEmail, sha256Hex(cleanEmail.toLowerCase(Locale.ROOT)), rec.displayName(), nowUtc);
      }
      return new DeliveryInstructionView(
          instructionId, tenantId, invoiceId, applicationId, deliveryType,
          "ADMIN_CONSOLE", resolvedTemplate, "PENDING", now, null, 0);
    });
  }

  public List<DeliveryInstructionView> listEmailDeliveries(long tenantId, long invoiceId) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(InvoiceMapper.class).listEmailDeliveries(tenantId, invoiceId).stream()
          .map(InvoiceService::mapDeliveryView)
          .toList();
    }
  }

  public DeliveryInstructionDetail getDeliveryInstruction(long tenantId, long instructionId) throws SQLException {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      InvoiceMapper mapper = session.getMapper(InvoiceMapper.class);
      DeliveryInstructionRowEntity row = mapper.findDeliveryInstructionDetail(tenantId, instructionId);
      if (row == null) {
        throw new BusinessException(INVOICE_NOT_FOUND);
      }
      long resolvedTenantId = row.getTenantId();
      DeliveryInstructionView view = mapDeliveryView(row);
      String invoiceNo = row.getInvoiceNo();
      Long pdfFileId = row.getPdfFileId();
      Long ofdFileId = row.getOfdFileId();
      List<EmailRecipientCmd> recipients = mapper.listDeliveryRecipients(resolvedTenantId, instructionId).stream()
          .map(r -> new EmailRecipientCmd(
              r.getRecipientType(),
              r.getEmailCiphertext(),
              r.getDisplayName()))
          .toList();
      return new DeliveryInstructionDetail(view, invoiceNo, pdfFileId, ofdFileId, recipients);
    }
  }

  /** Reconciles {@code UNKNOWN} invoice issue applications outside DB TX; persists official Nuonuo PDF/OFD/XML URLs. */
  public int reconcileUnknownInvoices(InvoiceProviderQueryPort port, int batchSize) throws SQLException {
    Objects.requireNonNull(port, "port must not be null");
    int limit = Math.max(1, Math.min(batchSize, 200));
    List<InvoiceApplicationRowEntity> rows;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      rows = session.getMapper(InvoiceMapper.class).listUnknownApplications(limit);
    }
    int resolved = 0;
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    NuonuoPdfUrlValidator validator = nuonuoPdfFetcher.validator();
    for (InvoiceApplicationRowEntity r : rows) {
      long tenantId = r.getTenantId();
      long appId = r.getId();
      String invoiceType = r.getInvoiceType();
      BigDecimal requestedAmount = r.getRequestedAmount() == null ? BigDecimal.ZERO : r.getRequestedAmount();
      String reqNo = r.getProviderRequestNo();
      int version = r.getVersion() == null ? 0 : r.getVersion();
      InvoiceProviderQueryPort.InvoiceQueryOutcome outcome = port.queryInvoiceIssue(tenantId, reqNo);
      if (outcome == null || outcome.status() == null) {
        continue;
      }
      String norm = outcome.status().trim().toUpperCase(Locale.ROOT);
      if (!"ISSUED".equals(norm) && !"FAILED".equals(norm) && !"REJECTED".equals(norm)) {
        continue;
      }
      if ("ISSUED".equals(norm) && (outcome.invoiceNo() == null || outcome.invoiceNo().isBlank())) {
        continue;
      }
      boolean updatedRow = inLocalTransaction((mapper, conn) -> {
        int updated = mapper.resolveUnknownApplicationCas(tenantId, appId, norm, version);
        if (updated != 1) {
          return false;
        }
        if ("ISSUED".equals(norm)) {
          long invoiceId = idGenerator.getAsLong();
          BigDecimal amt = outcome.amount() != null ? outcome.amount() : requestedAmount;
          BigDecimal taxAmt = outcome.taxAmount() != null ? outcome.taxAmount() : BigDecimal.ZERO;
          String provider = (outcome.provider() == null || outcome.provider().isBlank()) ? "UNKNOWN" : outcome.provider().trim();
          mapper.insertBlueInvoice(invoiceId, tenantId, outcome.invoiceNo().trim(), appId, provider, invoiceType, amt, taxAmt, null, nowUtc);
          String cleanPdf = validator.sanitizeOrNull(outcome.pdfUrl());
          String cleanOfd = validator.sanitizeOrNull(outcome.ofdUrl());
          String cleanXml = validator.sanitizeOrNull(outcome.xmlUrl());
          String cleanImg = sanitizeImgUrls(validator, outcome.imgUrls());
          if (cleanPdf != null || cleanOfd != null || cleanXml != null) {
            upsertProviderFileTx(
                mapper, tenantId, invoiceId, provider,
                hasText(outcome.providerInvoiceId()) ? outcome.providerInvoiceId().trim() : reqNo,
                cleanPdf, cleanOfd, cleanXml, cleanImg, "RECONCILE_QUERY", nowUtc);
          }
          if (auditLogWriter != null) {
            auditLogWriter.append(conn, AuditLogEntry.simple(
                tenantId, 0L, "INVOICE", invoiceId, "INVOICE_ISSUED_RECONCILED",
                "{\"appStatus\":\"UNKNOWN\"}",
                "{\"invoiceNo\":\"" + safeJson(outcome.invoiceNo().trim()) + "\",\"applicationId\":" + appId + "}",
                null, null, now));
          }
          Long primaryAllocationId = resolvePrimaryAllocationIdBestEffort(mapper, tenantId, appId);
          long custId = r.getCustomerId() == null ? 0L : r.getCustomerId();
          enqueueEventIfConfigured(
              conn, tenantId, "Invoice", Long.toString(invoiceId), 0L,
              EVENT_INVOICE_ISSUED,
              "{\"invoiceId\":" + invoiceId
                  + ",\"invoiceNo\":\"" + safeJson(outcome.invoiceNo().trim()) + "\""
                  + ",\"applicationId\":" + appId
                  + ",\"customerId\":" + custId
                  + ",\"invoiceType\":\"" + safeJson(invoiceType) + "\""
                  + ",\"amount\":\"" + amt.toPlainString() + "\""
                  + ",\"taxAmount\":\"" + taxAmt.toPlainString() + "\""
                  + ",\"provider\":\"" + safeJson(provider) + "\""
                  + ",\"allocationId\":" + (primaryAllocationId == null ? "null" : primaryAllocationId) + "}");
        } else {
          if (auditLogWriter != null) {
            auditLogWriter.append(conn, AuditLogEntry.simple(
                tenantId, 0L, "INVOICE_APP", appId, "INVOICE_APP_" + norm,
                "{\"status\":\"UNKNOWN\"}", "{\"status\":\"" + norm + "\"}", null, null, now));
          }
        }
        return true;
      });
      if (updatedRow) {
        if (!"ISSUED".equals(norm)) {
          // Release quota AFTER the local DB transaction commits so external RPC never blocks TX locks.
          quotaReservationPort.releaseQuotaBestEffort(tenantId, appId);
        }
        resolved++;
      }
    }
    return resolved;
  }

  /** Reconciles {@code UNKNOWN} red-flush applications outside DB TX via conditional CAS. */
  public int reconcileUnknownRedFlushes(InvoiceProviderQueryPort port, int batchSize) throws SQLException {
    Objects.requireNonNull(port, "port must not be null");
    int limit = Math.max(1, Math.min(batchSize, 200));
    List<RedFlushApplicationRowEntity> rows;
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      rows = session.getMapper(InvoiceMapper.class).listUnknownRedFlushApplications(limit);
    }
    int resolved = 0;
    Instant now = clock.instant();
    LocalDateTime nowUtc = toUtc(now);
    for (RedFlushApplicationRowEntity r : rows) {
      long tenantId = r.getTenantId();
      long redAppId = r.getId();
      long originalInvoiceId = r.getOriginalInvoiceId();
      String reqNo = r.getProviderRequestNo();
      InvoiceProviderQueryPort.InvoiceQueryOutcome outcome = port.queryRedFlush(tenantId, reqNo);
      if (outcome == null || outcome.status() == null) {
        continue;
      }
      String norm = outcome.status().trim().toUpperCase(Locale.ROOT);
      boolean succeeded = "SUCCEEDED".equals(norm) || "ISSUED".equals(norm) || "RED_FLUSHED".equals(norm);
      if (!succeeded && !"FAILED".equals(norm) && !"REJECTED".equals(norm)) {
        continue;
      }
      String targetStatus = succeeded ? "SUCCEEDED" : norm;
      boolean updatedRow = inLocalTransaction((mapper, conn) -> {
        int updated = mapper.resolveUnknownRedFlushApplicationCas(tenantId, redAppId, targetStatus);
        if (updated != 1) {
          return false;
        }
        if (succeeded) {
          long redId = idGenerator.getAsLong();
          InvoiceRowEntity orig = mapper.findInvoiceById(tenantId, originalInvoiceId);
          int flushed = mapper.redFlushInvoiceWithoutVersion(tenantId, originalInvoiceId, nowUtc);
          if (orig == null || flushed == 1) {
            mapper.insertInvoiceRelation(idGenerator.getAsLong(), tenantId, originalInvoiceId, redId);
            if (auditLogWriter != null) {
              auditLogWriter.append(conn, AuditLogEntry.simple(
                  tenantId, 0L, "INVOICE", originalInvoiceId, "INVOICE_RED_FLUSH_RECONCILED",
                  "{\"redAppStatus\":\"UNKNOWN\"}",
                  "{\"redAppId\":" + redAppId + ",\"redInvoiceId\":" + redId + ",\"status\":\"RED_FLUSHED\"}",
                  null, null, now));
            }
            long origAppId = (orig != null && orig.getApplicationId() != null) ? orig.getApplicationId() : 0L;
            long origCustId = (orig != null && orig.getCustomerId() != null) ? orig.getCustomerId() : 0L;
            String origInvNo = orig != null ? orig.getInvoiceNo() : "";
            BigDecimal origAmt = (orig != null && orig.getAmount() != null) ? orig.getAmount() : BigDecimal.ZERO;
            Long primaryAllocationId = origAppId > 0 ? resolvePrimaryAllocationIdBestEffort(mapper, tenantId, origAppId) : null;
            enqueueEventIfConfigured(
                conn, tenantId, "Invoice", Long.toString(originalInvoiceId), 1L,
                EVENT_INVOICE_RED_FLUSHED,
                "{\"invoiceId\":" + originalInvoiceId
                    + ",\"redInvoiceId\":" + redId
                    + ",\"redInvoiceNo\":\"RED-RECON-" + redId + "\""
                    + ",\"invoiceNo\":\"" + safeJson(origInvNo) + "\""
                    + ",\"applicationId\":" + origAppId
                    + ",\"customerId\":" + origCustId
                    + ",\"amount\":\"" + origAmt.toPlainString() + "\""
                    + ",\"allocationId\":" + (primaryAllocationId == null ? "null" : primaryAllocationId) + "}");
          }
        } else if (auditLogWriter != null) {
          auditLogWriter.append(conn, AuditLogEntry.simple(
              tenantId, 0L, "INVOICE_RED_APP", redAppId, "INVOICE_RED_APP_" + norm,
              "{\"status\":\"UNKNOWN\"}", "{\"status\":\"" + norm + "\"}", null, null, now));
        }
        return true;
      });
      if (updatedRow) {
        resolved++;
      }
    }
    return resolved;
  }

  public record CustomerInvoiceSummary(
      long id, String invoiceNo, long applicationId, String invoiceType,
      String blueOrRed, BigDecimal amount, BigDecimal taxAmount, String status, LocalDateTime issuedAt,
      String pdfUrl, String ofdUrl, String xmlUrl) {}

  public List<CustomerInvoiceSummary> listCustomerInvoices(long tenantId, long customerId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return session.getMapper(InvoiceMapper.class).listCustomerInvoices(tenantId, customerId).stream()
          .map(r -> new CustomerInvoiceSummary(
              r.getId(),
              r.getInvoiceNo(),
              r.getApplicationId(),
              r.getInvoiceType(),
              r.getBlueOrRed(),
              r.getAmount(),
              r.getTaxAmount(),
              r.getStatus(),
              r.getIssuedAt(),
              r.getPdfUrl(),
              r.getOfdUrl(),
              r.getXmlUrl()))
          .toList();
    }
  }

  private void enqueueEventIfConfigured(
      Connection conn,
      long tenantId,
      String aggregateType,
      String aggregateId,
      long aggregateVersion,
      String eventType,
      String dataJson) throws SQLException {
    if (outboxStore == null || internalContextProvider == null) {
      return;
    }
    String eventId = "evt-" + idGenerator.getAsLong();
    String payload = "{\"eventId\":\"" + eventId
        + "\",\"eventType\":\"" + eventType
        + "\",\"eventVersion\":\"1.0\""
        + ",\"aggregateType\":\"" + aggregateType + "\""
        + ",\"aggregateId\":\"" + aggregateId + "\""
        + ",\"aggregateVersion\":" + aggregateVersion
        + ",\"tenantId\":\"" + tenantId + "\""
        + ",\"traceId\":\"" + eventId + "\""
        + ",\"occurredAt\":\"" + clock.instant() + "\""
        + ",\"data\":" + dataJson + "}";
    OutboxEvent evt = new OutboxEvent(
        idGenerator.getAsLong(), tenantId, eventId, aggregateType,
        aggregateId, aggregateVersion, eventType, "1.0", payload);
    outboxStore.enqueue(conn, internalContextProvider.context(), "alop-invoice", evt);
  }

  private static Long resolvePrimaryAllocationIdBestEffort(InvoiceMapper mapper, long tenantId, long applicationId) {
    try {
      List<InvoiceApplicationItemRowEntity> items = mapper.listApplicationItems(tenantId, applicationId);
      if (items != null) {
        for (InvoiceApplicationItemRowEntity it : items) {
          if (it != null && it.getAllocationId() != null && it.getAllocationId() > 0) {
            return it.getAllocationId();
          }
        }
      }
    } catch (RuntimeException ignored) {
    }
    return null;
  }

  @FunctionalInterface
  private interface TxWork<T> {
    T run(InvoiceMapper mapper, Connection conn) throws SQLException;
  }

  private <T> T inLocalTransaction(TxWork<T> work) throws SQLException {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      Connection conn = session.getConnection();
      boolean prevAutoCommit = conn.getAutoCommit();
      if (prevAutoCommit) {
        conn.setAutoCommit(false);
      }
      boolean committed = false;
      try {
        InvoiceMapper mapper = session.getMapper(InvoiceMapper.class);
        T out = work.run(mapper, conn);
        session.flushStatements();
        conn.commit();
        committed = true;
        return out;
      } finally {
        if (!committed) {
          try {
            conn.rollback();
          } catch (SQLException ignored) {
          }
        }
        if (prevAutoCommit) {
          try {
            conn.setAutoCommit(true);
          } catch (SQLException ignored) {
          }
        }
      }
    }
  }

  private static BigDecimal resolveTaxRate(String invoiceType, BigDecimal override) {
    if (override != null && override.compareTo(BigDecimal.ZERO) >= 0 && override.compareTo(BigDecimal.ONE) < 0) {
      return override;
    }
    if (invoiceType != null && invoiceType.toUpperCase(Locale.ROOT).startsWith("VAT_SPECIAL")) {
      return new BigDecimal("0.09");
    }
    return new BigDecimal("0.06");
  }

  private static InvoiceApplicationSummary mapApplicationSummary(InvoiceApplicationRowEntity r) {
    return new InvoiceApplicationSummary(
        r.getId(),
        r.getApplicationNo(),
        r.getCustomerId() == null ? 0L : r.getCustomerId(),
        r.getInvoiceType(),
        r.getTitle(),
        r.getRequestedAmount() == null ? BigDecimal.ZERO : r.getRequestedAmount(),
        r.getStatus(),
        r.getSubmittedAt(),
        r.getVersion() == null ? 0 : r.getVersion());
  }

  private static InvoiceSummary mapInvoiceSummary(InvoiceRowEntity r) {
    return new InvoiceSummary(
        r.getId(),
        r.getInvoiceNo(),
        r.getApplicationId() == null ? 0L : r.getApplicationId(),
        r.getApplicationNo(),
        r.getCustomerId(),
        r.getTitle(),
        r.getProvider(),
        r.getInvoiceType(),
        r.getBlueOrRed(),
        r.getAmount() == null ? BigDecimal.ZERO : r.getAmount(),
        r.getTaxAmount() == null ? BigDecimal.ZERO : r.getTaxAmount(),
        r.getStatus(),
        r.getIssuedAt(),
        r.getVersion() == null ? 0 : r.getVersion(),
        firstNonBlankString(r.getProviderSerialNo(), r.getProviderInvoiceId()),
        r.getPdfUrl(),
        r.getOfdUrl(),
        r.getXmlUrl(),
        r.getFileSyncedAt());
  }

  private static String sanitizeImgUrls(NuonuoPdfUrlValidator validator, String raw) {
    if (!hasText(raw)) {
      return null;
    }
    String joined = java.util.Arrays.stream(raw.split(","))
        .map(String::trim)
        .filter(validator::isAllowed)
        .collect(Collectors.joining(","));
    return joined.isEmpty() ? null : joined;
  }

  private static String firstNonBlank(JsonNode node, String... fields) {
    for (String f : fields) {
      if (node.hasNonNull(f)) {
        String v = node.path(f).asText("").trim();
        if (!v.isEmpty()) {
          return v;
        }
      }
    }
    return null;
  }

  private static String firstNonBlankString(String... vals) {
    for (String v : vals) {
      if (hasText(v)) {
        return v.trim();
      }
    }
    return null;
  }

  private static boolean hasText(String s) {
    return s != null && !s.isBlank();
  }

  private record ScopeFilter(String mode, Long userId) {}

  private static ScopeFilter resolveScope(long tenantId) {
    DataScopeContext ds = DataScopeContextHolder.get().orElse(null);
    if (ds == null || ds.tenantId() != tenantId) {
      return new ScopeFilter("ALL", null);
    }
    return switch (ds.scopeType()) {
      case ALL -> new ScopeFilter("ALL", null);
      case SELF -> new ScopeFilter("SELF", ds.userId());
      case ORG_ONLY, ORG_AND_SUB, TEAM -> new ScopeFilter("DENY", null);
    };
  }

  private static DeliveryInstructionView mapDeliveryView(DeliveryInstructionRowEntity r) {
    return new DeliveryInstructionView(
        r.getId(),
        r.getTenantId(),
        r.getInvoiceId(),
        r.getApplicationId(),
        r.getDeliveryType(),
        r.getSource(),
        r.getTemplateCode(),
        r.getStatus(),
        toInstant(r.getRequestedAt()),
        toInstant(r.getSentAt()),
        r.getVersion() == null ? 0 : r.getVersion());
  }

  private static String safeJson(String raw) {
    return raw == null ? "" : raw.replace("\\", "\\\\").replace("\"", "\\\"");
  }

  private static LocalDateTime toUtc(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Instant toInstant(LocalDateTime ldt) {
    return ldt == null ? null : ldt.toInstant(ZoneOffset.UTC);
  }

  public String nextApplicationNo() {
    return "INVAPP-" + idGenerator.getAsLong();
  }

  private static boolean isDuplicateKey(Throwable ex) {
    Throwable cur = ex;
    while (cur != null) {
      if (cur instanceof SQLException sqlEx) {
        String state = sqlEx.getSQLState();
        int code = sqlEx.getErrorCode();
        if ("23000".equals(state) || "23505".equals(state) || code == 1062 || code == 23505) {
          return true;
        }
      }
      String msg = cur.getMessage();
      if (msg != null && (msg.contains("Duplicate entry") || msg.contains("Unique index")
          || msg.contains("UNIQUE constraint") || msg.contains("23505"))) {
        return true;
      }
      cur = cur.getCause();
    }
    return false;
  }

  private static String sha256Hex(String input) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
