package cc.ivera.alop.operations.infrastructure.persistence.mapper;

import cc.ivera.alop.operations.infrastructure.persistence.entity.WorkOrderRowEntity;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for operations work orders. */
public interface OperationsWorkOrderMapper {

  int insertWorkOrder(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("workOrderNo") String workOrderNo,
      @Param("type") String type,
      @Param("resourceUnitId") Long resourceUnitId,
      @Param("priority") String priority,
      @Param("slaDueAt") LocalDateTime slaDueAt,
      @Param("description") String description);

  int insertWorkOrderForCustomer(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId,
      @Param("workOrderNo") String workOrderNo,
      @Param("type") String type,
      @Param("resourceUnitId") Long resourceUnitId,
      @Param("priority") String priority,
      @Param("slaDueAt") LocalDateTime slaDueAt,
      @Param("description") String description);

  int assignAndCompleteCas(
      @Param("tenantId") long tenantId,
      @Param("workOrderId") long workOrderId,
      @Param("assigneeId") long assigneeId);

  String findStatus(@Param("tenantId") long tenantId, @Param("workOrderId") long workOrderId);

  List<WorkOrderRowEntity> listCustomerWorkOrders(
      @Param("tenantId") long tenantId,
      @Param("customerId") long customerId);

  WorkOrderRowEntity findCustomerWorkOrder(
      @Param("tenantId") long tenantId,
      @Param("workOrderId") long workOrderId,
      @Param("customerId") long customerId);
}
