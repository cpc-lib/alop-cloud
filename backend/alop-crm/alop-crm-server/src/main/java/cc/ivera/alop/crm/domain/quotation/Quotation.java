package cc.ivera.alop.crm.domain.quotation;

import cc.ivera.alop.crm.api.enums.QuotationStatus;
import cc.ivera.alop.crm.domain.model.CrmErrors;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Quotation aggregate root managing version history and immutable sent versions. */
public class Quotation {

  public long id;
  public long tenantId;
  public String quotationNo;
  public long customerId;
  public long opportunityId;
  public int currentVersionNo;
  public QuotationStatus status;
  public int version;
  public transient int persistedVersion;
  public final List<QuotationVersion> versions = new ArrayList<>();

  public static Quotation create(
      long id, long tenantId, String quotationNo, long customerId, long opportunityId,
      QuotationVersion firstVersion) {
    if (id <= 0 || tenantId <= 0 || customerId <= 0 || opportunityId <= 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    if (quotationNo == null || quotationNo.isBlank() || firstVersion == null) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    Quotation q = new Quotation();
    q.id = id;
    q.tenantId = tenantId;
    q.quotationNo = quotationNo.trim();
    q.customerId = customerId;
    q.opportunityId = opportunityId;
    q.currentVersionNo = firstVersion.versionNo;
    q.status = firstVersion.status;
    q.version = 0;
    q.versions.add(firstVersion);
    return q;
  }

  public static Quotation rehydrate(
      long id, long tenantId, String quotationNo, long customerId, long opportunityId,
      int currentVersionNo, QuotationStatus status, int version, List<QuotationVersion> versions) {
    Quotation q = new Quotation();
    q.id = id;
    q.tenantId = tenantId;
    q.quotationNo = quotationNo;
    q.customerId = customerId;
    q.opportunityId = opportunityId;
    q.currentVersionNo = currentVersionNo;
    q.status = status;
    q.version = version;
    q.persistedVersion = version;
    if (versions != null) {
      q.versions.addAll(versions);
    }
    return q;
  }

  public QuotationVersion currentVersion() {
    return versions.stream()
        .filter(v -> v.versionNo == currentVersionNo)
        .findFirst()
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND));
  }

  public QuotationVersion version(int versionNo) {
    return versions.stream()
        .filter(v -> v.versionNo == versionNo)
        .findFirst()
        .orElseThrow(() -> new BusinessException(CrmErrors.NOT_FOUND));
  }

  public QuotationVersion addVersion(QuotationVersion newVersion) {
    Objects.requireNonNull(newVersion, "newVersion must not be null");
    QuotationVersion current = currentVersion();
    if (!current.isImmutable()) {
      throw new BusinessException(CrmErrors.IMMUTABLE_VERSION);
    }
    if (current.status == QuotationStatus.ACCEPTED) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    if (newVersion.versionNo != currentVersionNo + 1) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    versions.add(newVersion);
    currentVersionNo = newVersion.versionNo;
    status = newVersion.status;
    version++;
    return newVersion;
  }

  public void submitForApproval(int versionNo) {
    currentVersion(versionNo).submitForApproval();
    status = QuotationStatus.PENDING_APPROVAL;
    version++;
  }

  public void approve(int versionNo, String approvalInstanceId) {
    currentVersion(versionNo).approve(approvalInstanceId);
    status = QuotationStatus.APPROVED;
    version++;
  }

  public void rejectApproval(int versionNo) {
    currentVersion(versionNo).rejectApproval();
    status = QuotationStatus.DRAFT;
    version++;
  }

  public void send(int versionNo, Instant now) {
    currentVersion(versionNo).send(now);
    status = QuotationStatus.SENT;
    version++;
  }

  public void accept(int versionNo, Instant now) {
    currentVersion(versionNo).accept(now);
    status = QuotationStatus.ACCEPTED;
    version++;
  }

  public void reject(int versionNo) {
    currentVersion(versionNo).reject();
    status = QuotationStatus.REJECTED;
    version++;
  }

  public boolean expireIfDue(Instant now) {
    if (currentVersion().expireIfDue(now)) {
      status = QuotationStatus.EXPIRED;
      version++;
      return true;
    }
    return false;
  }

  public BigDecimal currentTotalAmount() {
    return currentVersion().totalAmount;
  }

  private QuotationVersion currentVersion(int versionNo) {
    if (versionNo != currentVersionNo) {
      throw new BusinessException(CrmErrors.IMMUTABLE_VERSION);
    }
    return currentVersion();
  }
}
