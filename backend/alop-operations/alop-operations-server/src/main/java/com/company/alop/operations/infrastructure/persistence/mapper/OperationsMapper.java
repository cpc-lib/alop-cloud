package com.company.alop.operations.infrastructure.persistence.mapper;

import com.company.alop.operations.infrastructure.persistence.entity.ComplaintEntity;
import com.company.alop.operations.infrastructure.persistence.entity.ConflictTaskEntity;
import com.company.alop.operations.infrastructure.persistence.entity.HandoverEvidenceEntity;
import com.company.alop.operations.infrastructure.persistence.entity.HandoverOperationEntity;
import com.company.alop.operations.infrastructure.persistence.entity.MaintenanceOrderEntity;
import com.company.alop.operations.infrastructure.persistence.entity.RenovationOrderEntity;
import com.company.alop.operations.infrastructure.persistence.entity.WorkOrderEntity;
import com.company.alop.operations.infrastructure.persistence.entity.WorkOrderLogEntity;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for operations domain aggregates. */
public interface OperationsMapper {

  int insertWorkOrder(WorkOrderEntity entity);

  int updateWorkOrder(WorkOrderEntity entity);

  WorkOrderEntity findWorkOrderById(
      @Param("tenantId") long tenantId, @Param("id") long id);

  WorkOrderEntity findWorkOrderByExternalTicketId(
      @Param("tenantId") long tenantId, @Param("externalTicketId") String externalTicketId);

  List<WorkOrderEntity> listOpenWorkOrders(@Param("tenantId") long tenantId);

  List<WorkOrderEntity> listWorkOrdersByCustomer(
      @Param("tenantId") long tenantId, @Param("customerId") long customerId);

  int insertWorkOrderLog(WorkOrderLogEntity entity);

  List<WorkOrderLogEntity> listWorkOrderLogs(
      @Param("tenantId") long tenantId, @Param("workOrderId") long workOrderId);

  int insertRenovation(RenovationOrderEntity entity);

  int updateRenovation(RenovationOrderEntity entity);

  RenovationOrderEntity findRenovationById(
      @Param("tenantId") long tenantId, @Param("id") long id);

  List<RenovationOrderEntity> listRenovationsByResource(
      @Param("tenantId") long tenantId, @Param("resourceUnitId") long resourceUnitId);

  int insertMaintenance(MaintenanceOrderEntity entity);

  int updateMaintenance(MaintenanceOrderEntity entity);

  MaintenanceOrderEntity findMaintenanceById(
      @Param("tenantId") long tenantId, @Param("id") long id);

  int insertComplaint(ComplaintEntity entity);

  int updateComplaint(ComplaintEntity entity);

  ComplaintEntity findComplaintById(
      @Param("tenantId") long tenantId, @Param("id") long id);

  List<ComplaintEntity> listComplaintsByCustomer(
      @Param("tenantId") long tenantId, @Param("customerId") long customerId);

  int insertHandover(HandoverOperationEntity entity);

  int updateHandover(HandoverOperationEntity entity);

  HandoverOperationEntity findHandoverById(
      @Param("tenantId") long tenantId, @Param("id") long id);

  int deleteHandoverEvidence(
      @Param("tenantId") long tenantId, @Param("handoverId") long handoverId);

  int insertHandoverEvidence(HandoverEvidenceEntity entity);

  List<HandoverEvidenceEntity> listHandoverEvidence(
      @Param("tenantId") long tenantId, @Param("handoverId") long handoverId);

  int insertConflictTask(ConflictTaskEntity entity);

  int updateConflictTask(ConflictTaskEntity entity);

  ConflictTaskEntity findConflictTaskById(
      @Param("tenantId") long tenantId, @Param("id") long id);

  List<ConflictTaskEntity> listOpenConflictTasksByResource(
      @Param("tenantId") long tenantId, @Param("resourceUnitId") long resourceUnitId);

  int countOutboxByStatus(@Param("status") String status);
}
