package cc.ivera.alop.invoice.domain.invoice;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.invoice.api.enums.InvoiceStatus;
import cc.ivera.alop.invoice.domain.model.InvoiceErrors;
import java.math.BigDecimal;
import java.util.Objects;

/** Invoice aggregate; provider uncertainty is resolved by query, never by blind re-issue. */
public final class Invoice {
    private final long id;
    private final long tenantId;
    private final String applicationNo;
    private final BigDecimal amount;
    private InvoiceStatus status;
    private String providerInvoiceNo;
    private int version;
    private transient int persistedVersion = -1;

    private Invoice(long id, long tenantId, String applicationNo, BigDecimal amount) {
        if (id <= 0 || tenantId <= 0) {
            throw new IllegalArgumentException("id and tenantId must be positive");
        }
        if (applicationNo == null || applicationNo.isBlank()) {
            throw new IllegalArgumentException("applicationNo must not be blank");
        }
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException("amount must be positive");
        }
        this.id = id;
        this.tenantId = tenantId;
        this.applicationNo = applicationNo;
        this.amount = amount.setScale(2);
        this.status = InvoiceStatus.DRAFT;
        this.version = 0;
    }

    public static Invoice draft(long id, long tenantId, String applicationNo, BigDecimal amount) {
        return new Invoice(id, tenantId, applicationNo, amount);
    }

    public static Invoice reconstitute(
            long id,
            long tenantId,
            String applicationNo,
            BigDecimal amount,
            InvoiceStatus status,
            String providerInvoiceNo) {
        return reconstitute(id, tenantId, applicationNo, amount, status, providerInvoiceNo, 0);
    }

    public static Invoice reconstitute(
            long id,
            long tenantId,
            String applicationNo,
            BigDecimal amount,
            InvoiceStatus status,
            String providerInvoiceNo,
            int version) {
        Invoice invoice = new Invoice(id, tenantId, applicationNo, amount);
        invoice.status = Objects.requireNonNull(status, "status");
        invoice.providerInvoiceNo = providerInvoiceNo;
        invoice.version = Math.max(0, version);
        invoice.persistedVersion = invoice.version;
        return invoice;
    }

    public long id() {
        return id;
    }

    public long tenantId() {
        return tenantId;
    }

    public String applicationNo() {
        return applicationNo;
    }

    public BigDecimal amount() {
        return amount;
    }

    public InvoiceStatus status() {
        return status;
    }

    public String providerInvoiceNo() {
        return providerInvoiceNo;
    }

    public int version() {
        return version;
    }

    public int persistedVersion() {
        return persistedVersion;
    }

    public void markPersisted(int persistedVersion) {
        this.persistedVersion = persistedVersion;
        this.version = persistedVersion;
    }

    public void submit() {
        move(InvoiceStatus.DRAFT, InvoiceStatus.SUBMITTED);
    }

    public void approve() {
        move(InvoiceStatus.SUBMITTED, InvoiceStatus.APPROVED);
    }

    public void requestIssue() {
        move(InvoiceStatus.APPROVED, InvoiceStatus.ISSUING);
    }

    public void providerSuccess(String providerInvoiceNo) {
        if (providerInvoiceNo == null || providerInvoiceNo.isBlank()) {
            throw new BusinessException(InvoiceErrors.PROVIDER_RESULT_REQUIRED);
        }
        move(InvoiceStatus.ISSUING, InvoiceStatus.ISSUED);
        this.providerInvoiceNo = providerInvoiceNo;
    }

    public void providerFail() {
        move(InvoiceStatus.ISSUING, InvoiceStatus.FAILED);
    }

    public void providerUnknown() {
        move(InvoiceStatus.ISSUING, InvoiceStatus.UNKNOWN);
    }

    public void querySuccess() {
        move(InvoiceStatus.UNKNOWN, InvoiceStatus.ISSUED);
    }

    public void queryFail() {
        move(InvoiceStatus.UNKNOWN, InvoiceStatus.FAILED);
    }

    public void requestRedFlush() {
        move(InvoiceStatus.ISSUED, InvoiceStatus.RED_FLUSHING);
    }

    public void redSuccess() {
        move(InvoiceStatus.RED_FLUSHING, InvoiceStatus.RED_FLUSHED);
    }

    private void move(InvoiceStatus expected, InvoiceStatus target) {
        if (status != expected) {
            throw new BusinessException(InvoiceErrors.INVALID_STATE);
        }
        status = Objects.requireNonNull(target, "target");
        version++;
    }
}
