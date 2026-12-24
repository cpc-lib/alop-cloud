package com.company.alop.operations.infrastructure.persistence.mapper;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

@Mapper
public interface WorkOrderBillingDispatchMapper {

  Map<String, Object> findChargeByWorkOrder(
      @Param("tenantId") long tenantId,
      @Param("workOrderId") long workOrderId);

  int insertCharge(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("workOrderId") long workOrderId,
      @Param("chargeMode") String chargeMode,
      @Param("payerType") String payerType,
      @Param("responsibilityReason") String responsibilityReason,
      @Param("materialFee") BigDecimal materialFee,
      @Param("laborFee") BigDecimal laborFee,
      @Param("totalAmount") BigDecimal totalAmount,
      @Param("vendorSettleAmount") BigDecimal vendorSettleAmount,
      @Param("currency") String currency,
      @Param("paymentStatus") String paymentStatus,
      @Param("updatedAt") LocalDateTime updatedAt);

  int updateCharge(
      @Param("tenantId") long tenantId,
      @Param("workOrderId") long workOrderId,
      @Param("expectedVersion") int expectedVersion,
      @Param("chargeMode") String chargeMode,
      @Param("payerType") String payerType,
      @Param("responsibilityReason") String responsibilityReason,
      @Param("materialFee") BigDecimal materialFee,
      @Param("laborFee") BigDecimal laborFee,
      @Param("totalAmount") BigDecimal totalAmount,
      @Param("vendorSettleAmount") BigDecimal vendorSettleAmount,
      @Param("paymentStatus") String paymentStatus,
      @Param("updatedAt") LocalDateTime updatedAt);

  int confirmChargeQuote(
      @Param("tenantId") long tenantId,
      @Param("workOrderId") long workOrderId,
      @Param("expectedVersion") int expectedVersion,
      @Param("confirmedAt") LocalDateTime confirmedAt);

  int insertDispatch(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("workOrderId") long workOrderId,
      @Param("dispatchMode") String dispatchMode,
      @Param("assigneeType") String assigneeType,
      @Param("assigneeId") Long assigneeId,
      @Param("supplierId") Long supplierId,
      @Param("status") String status,
      @Param("respondDeadlineAt") LocalDateTime respondDeadlineAt,
      @Param("acceptedAt") LocalDateTime acceptedAt,
      @Param("warrantyDays") int warrantyDays,
      @Param("updatedAt") LocalDateTime updatedAt);

  Map<String, Object> findDispatchById(
      @Param("tenantId") long tenantId,
      @Param("dispatchId") long dispatchId);

  List<Map<String, Object>> listDispatchesByWorkOrder(
      @Param("tenantId") long tenantId,
      @Param("workOrderId") long workOrderId);

  List<Map<String, Object>> listOpenPoolDispatches(
      @Param("tenantId") long tenantId,
      @Param("limit") int limit);

  List<Map<String, Object>> listDispatchesByAssignee(
      @Param("tenantId") long tenantId,
      @Param("assigneeId") long assigneeId,
      @Param("limit") int limit);

  int claimPoolDispatch(
      @Param("tenantId") long tenantId,
      @Param("dispatchId") long dispatchId,
      @Param("expectedVersion") int expectedVersion,
      @Param("assigneeType") String assigneeType,
      @Param("assigneeId") long assigneeId,
      @Param("supplierId") Long supplierId,
      @Param("acceptedAt") LocalDateTime acceptedAt);

  int checkinDispatch(
      @Param("tenantId") long tenantId,
      @Param("dispatchId") long dispatchId,
      @Param("expectedVersion") int expectedVersion,
      @Param("checkinLat") BigDecimal checkinLat,
      @Param("checkinLng") BigDecimal checkinLng,
      @Param("beforeFileIds") String beforeFileIds,
      @Param("arrivedAt") LocalDateTime arrivedAt);

  int completeDispatch(
      @Param("tenantId") long tenantId,
      @Param("dispatchId") long dispatchId,
      @Param("expectedVersion") int expectedVersion,
      @Param("afterFileIds") String afterFileIds,
      @Param("completedAt") LocalDateTime completedAt);
}
