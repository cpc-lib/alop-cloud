package cc.ivera.alop.payment.infrastructure.persistence.mapper;

import cc.ivera.alop.payment.infrastructure.persistence.entity.WithdrawOrderEntity;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface WithdrawOrderMapper {

  WithdrawOrderEntity findByWithdrawNo(
      @Param("tenantId") long tenantId,
      @Param("withdrawNo") String withdrawNo);

  WithdrawOrderEntity findById(
      @Param("tenantId") long tenantId,
      @Param("id") long id);

  List<WithdrawOrderEntity> listByApplicant(
      @Param("tenantId") long tenantId,
      @Param("applicantUserId") long applicantUserId,
      @Param("limit") int limit);

  List<WithdrawOrderEntity> listAll(
      @Param("tenantId") long tenantId,
      @Param("status") String status,
      @Param("limit") int limit);

  List<WithdrawOrderEntity> listUnknownWithdraws(
      @Param("limit") int limit);

  int insert(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("withdrawNo") String withdrawNo,
      @Param("applicantUserId") long applicantUserId,
      @Param("sourceType") String sourceType,
      @Param("sourceId") long sourceId,
      @Param("channel") String channel,
      @Param("merchantMode") String merchantMode,
      @Param("credentialRef") String credentialRef,
      @Param("amount") BigDecimal amount,
      @Param("currency") String currency,
      @Param("payeeName") String payeeName,
      @Param("payeeAccountMasked") String payeeAccountMasked,
      @Param("payeeBankName") String payeeBankName,
      @Param("originalPaymentNo") String originalPaymentNo,
      @Param("status") String status,
      @Param("now") LocalDateTime now);

  int transitionStatus(
      @Param("tenantId") long tenantId,
      @Param("id") long id,
      @Param("expectedVersion") int expectedVersion,
      @Param("allowedFromStatuses") List<String> allowedFromStatuses,
      @Param("targetStatus") String targetStatus,
      @Param("providerBillNo") String providerBillNo,
      @Param("failReason") String failReason,
      @Param("reviewedBy") Long reviewedBy,
      @Param("reviewedAt") LocalDateTime reviewedAt,
      @Param("finishedAt") LocalDateTime finishedAt,
      @Param("now") LocalDateTime now);
}
