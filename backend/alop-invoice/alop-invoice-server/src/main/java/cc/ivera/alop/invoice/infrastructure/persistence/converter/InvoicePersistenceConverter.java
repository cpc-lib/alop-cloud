package cc.ivera.alop.invoice.infrastructure.persistence.converter;

import cc.ivera.alop.invoice.api.enums.InvoiceStatus;
import cc.ivera.alop.invoice.domain.application.DeliveryMode;
import cc.ivera.alop.invoice.domain.application.InvoiceApplicationItem;
import cc.ivera.alop.invoice.domain.application.InvoiceApplicationRecord;
import cc.ivera.alop.invoice.domain.redflush.RedFlushApplication;
import cc.ivera.alop.invoice.domain.redflush.RedFlushStatus;
import cc.ivera.alop.invoice.domain.relation.InvoiceRelation;
import cc.ivera.alop.invoice.domain.relation.InvoiceRelationType;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.InvoiceApplicationEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.InvoiceRelationEntity;
import cc.ivera.alop.invoice.infrastructure.persistence.entity.RedFlushApplicationEntity;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/** Stateless bidirectional converter between persistence entities and domain aggregates. */
public final class InvoicePersistenceConverter {

  private InvoicePersistenceConverter() {}

  public static InvoiceApplicationEntity toEntity(InvoiceApplicationRecord domain) {
    InvoiceApplicationEntity e = new InvoiceApplicationEntity();
    e.setId(domain.id());
    e.setTenantId(domain.tenantId());
    e.setApplicationNo(domain.applicationNo());
    e.setCustomerId(domain.customerId());
    e.setInvoiceType(domain.invoiceType());
    e.setTitle(domain.title());
    e.setRequestedAmount(domain.requestedAmount());
    e.setDeliveryMode(domain.deliveryMode().name());
    e.setStatus(domain.status().name());
    e.setProviderRequestNo(domain.providerRequestNo());
    e.setSubmittedAt(toUtc(domain.submittedAt()));
    e.setVersion(domain.version());
    return e;
  }

  public static InvoiceApplicationRecord toDomain(
      InvoiceApplicationEntity e, List<InvoiceApplicationItem> items) {
    return InvoiceApplicationRecord.reconstitute(
        e.getId(),
        e.getTenantId(),
        e.getApplicationNo(),
        e.getCustomerId(),
        e.getInvoiceType(),
        e.getTitle(),
        e.getRequestedAmount(),
        e.getDeliveryMode() == null ? DeliveryMode.NONE : DeliveryMode.valueOf(e.getDeliveryMode()),
        items,
        InvoiceStatus.valueOf(e.getStatus()),
        e.getProviderRequestNo(),
        toInstant(e.getSubmittedAt()),
        e.getVersion());
  }

  public static InvoiceRelationEntity toEntity(InvoiceRelation domain) {
    InvoiceRelationEntity e = new InvoiceRelationEntity();
    e.setId(domain.id());
    e.setTenantId(domain.tenantId());
    e.setSourceInvoiceId(domain.sourceInvoiceId());
    e.setTargetInvoiceId(domain.targetInvoiceId());
    e.setRelationType(domain.relationType().name());
    e.setCreatedAt(toUtc(domain.createdAt()));
    return e;
  }

  public static InvoiceRelation toDomain(InvoiceRelationEntity e) {
    return new InvoiceRelation(
        e.getId(),
        e.getTenantId(),
        e.getSourceInvoiceId(),
        e.getTargetInvoiceId(),
        InvoiceRelationType.valueOf(e.getRelationType()),
        toInstant(e.getCreatedAt()));
  }

  public static RedFlushApplicationEntity toEntity(RedFlushApplication domain) {
    RedFlushApplicationEntity e = new RedFlushApplicationEntity();
    e.setId(domain.id());
    e.setTenantId(domain.tenantId());
    e.setOriginalInvoiceId(domain.originalInvoiceId());
    e.setReason(domain.reason());
    e.setRequestedAt(toUtc(domain.requestedAt()));
    e.setStatus(domain.status().name());
    e.setProviderRequestNo(domain.providerRequestNo());
    e.setRedInvoiceId(domain.redInvoiceId());
    e.setRedInvoiceNo(domain.redInvoiceNo());
    e.setVersion(domain.version());
    return e;
  }

  public static RedFlushApplication toDomain(RedFlushApplicationEntity e) {
    return RedFlushApplication.reconstitute(
        e.getId(),
        e.getTenantId(),
        e.getOriginalInvoiceId(),
        e.getReason(),
        toInstant(e.getRequestedAt()),
        RedFlushStatus.valueOf(e.getStatus()),
        e.getProviderRequestNo(),
        e.getRedInvoiceId(),
        e.getRedInvoiceNo(),
        e.getVersion());
  }

  private static LocalDateTime toUtc(Instant instant) {
    return instant == null ? null : LocalDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  private static Instant toInstant(LocalDateTime dateTime) {
    return dateTime == null ? null : dateTime.toInstant(ZoneOffset.UTC);
  }
}
