package com.company.alop.operations.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import com.company.alop.operations.domain.conflicttask.ConflictTask;
import com.company.alop.operations.domain.customerissue.Complaint;
import com.company.alop.operations.domain.handoveroperation.HandoverOperation;
import com.company.alop.operations.domain.maintenance.MaintenanceOrder;
import com.company.alop.operations.domain.renovation.RenovationOrder;
import com.company.alop.operations.domain.repository.ComplaintRepository;
import com.company.alop.operations.domain.repository.ConflictTaskRepository;
import com.company.alop.operations.domain.repository.HandoverOperationRepository;
import com.company.alop.operations.domain.repository.MaintenanceRepository;
import com.company.alop.operations.domain.repository.RenovationRepository;
import com.company.alop.operations.domain.repository.WorkOrderRepository;
import com.company.alop.operations.domain.workorder.OperationWorkOrder;
import com.company.alop.operations.domain.workorder.WorkOrderLog;
import com.company.alop.operations.infrastructure.persistence.converter.OperationsConverter;
import com.company.alop.operations.infrastructure.persistence.entity.HandoverEvidenceEntity;
import com.company.alop.operations.infrastructure.persistence.entity.WorkOrderLogEntity;
import com.company.alop.operations.infrastructure.persistence.mapper.OperationsMapper;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus + XML persistence adapter for operations domain repositories. */
public class MybatisOperationsRepository implements WorkOrderRepository, RenovationRepository,
    MaintenanceRepository, ComplaintRepository, HandoverOperationRepository, ConflictTaskRepository {

  private final SqlSessionFactory sqlSessionFactory;
  private final LongSupplier ids;

  public MybatisOperationsRepository(DataSource dataSource, LongSupplier ids) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(OperationsMapper.class), List.of("mapper/OperationsMapper.xml")), ids);
  }

  public MybatisOperationsRepository(SqlSessionFactory sqlSessionFactory, LongSupplier ids) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    this.ids = Objects.requireNonNull(ids, "ids must not be null");
  }

  private <T> T read(Function<OperationsMapper, T> fn) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return fn.apply(session.getMapper(OperationsMapper.class));
    }
  }

  private <T> T write(Function<OperationsMapper, T> fn) {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      try {
        T result = fn.apply(session.getMapper(OperationsMapper.class));
        session.commit();
        return result;
      } catch (RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  @Override
  public Optional<OperationWorkOrder> findWorkOrder(long tenantId, long workOrderId) {
    return read(m -> Optional.ofNullable(m.findWorkOrderById(tenantId, workOrderId))
        .map(OperationsConverter::toDomain));
  }

  @Override
  public Optional<OperationWorkOrder> findByExternalTicketId(long tenantId, String externalTicketId) {
    return read(m -> Optional.ofNullable(m.findWorkOrderByExternalTicketId(tenantId, externalTicketId))
        .map(OperationsConverter::toDomain));
  }

  @Override
  public List<OperationWorkOrder> findOpenWorkOrders(long tenantId) {
    return read(m -> {
      List<OperationWorkOrder> list = new ArrayList<>();
      for (var row : m.listOpenWorkOrders(tenantId)) {
        list.add(OperationsConverter.toDomain(row));
      }
      return list;
    });
  }

  @Override
  public List<OperationWorkOrder> findByCustomer(long tenantId, long customerId) {
    return read(m -> {
      List<OperationWorkOrder> list = new ArrayList<>();
      for (var row : m.listWorkOrdersByCustomer(tenantId, customerId)) {
        list.add(OperationsConverter.toDomain(row));
      }
      return list;
    });
  }

  @Override
  public void save(OperationWorkOrder workOrder) {
    write(m -> {
      var existing = m.findWorkOrderById(workOrder.tenantId, workOrder.id);
      if (existing == null) {
        return m.insertWorkOrder(OperationsConverter.toEntity(workOrder));
      }
      int updated = m.updateWorkOrder(OperationsConverter.toEntity(workOrder));
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return updated;
    });
  }

  @Override
  public void appendLog(WorkOrderLog log) {
    WorkOrderLogEntity e = new WorkOrderLogEntity();
    e.id = log.id();
    e.tenantId = log.tenantId();
    e.workOrderId = log.workOrderId();
    e.action = log.action();
    e.fromStatus = log.fromStatus();
    e.toStatus = log.toStatus();
    e.operatorId = log.operatorId();
    e.remark = log.remark();
    e.occurredAt = log.occurredAt();
    write(m -> m.insertWorkOrderLog(e));
  }

  @Override
  public List<WorkOrderLog> findLogs(long tenantId, long workOrderId) {
    return read(m -> m.listWorkOrderLogs(tenantId, workOrderId).stream()
        .map(OperationsConverter::toDomain).toList());
  }

  @Override
  public Optional<RenovationOrder> findRenovation(long tenantId, long renovationOrderId) {
    return read(m -> Optional.ofNullable(m.findRenovationById(tenantId, renovationOrderId))
        .map(OperationsConverter::toDomain));
  }

  @Override
  public List<RenovationOrder> findByResource(long tenantId, long resourceUnitId) {
    return read(m -> m.listRenovationsByResource(tenantId, resourceUnitId).stream()
        .map(OperationsConverter::toDomain).toList());
  }

  @Override
  public void save(RenovationOrder renovationOrder) {
    write(m -> {
      var existing = m.findRenovationById(renovationOrder.tenantId, renovationOrder.id);
      if (existing == null) {
        return m.insertRenovation(OperationsConverter.toEntity(renovationOrder));
      }
      int updated = m.updateRenovation(OperationsConverter.toEntity(renovationOrder));
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return updated;
    });
  }

  @Override
  public Optional<MaintenanceOrder> findMaintenance(long tenantId, long maintenanceOrderId) {
    return read(m -> Optional.ofNullable(m.findMaintenanceById(tenantId, maintenanceOrderId))
        .map(OperationsConverter::toDomain));
  }

  @Override
  public void save(MaintenanceOrder maintenanceOrder) {
    write(m -> {
      var existing = m.findMaintenanceById(maintenanceOrder.tenantId, maintenanceOrder.id);
      if (existing == null) {
        return m.insertMaintenance(OperationsConverter.toEntity(maintenanceOrder));
      }
      int updated = m.updateMaintenance(OperationsConverter.toEntity(maintenanceOrder));
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return updated;
    });
  }

  @Override
  public Optional<Complaint> findComplaint(long tenantId, long complaintId) {
    return read(m -> Optional.ofNullable(m.findComplaintById(tenantId, complaintId))
        .map(OperationsConverter::toDomain));
  }

  @Override
  public List<Complaint> findComplaintsByCustomer(long tenantId, long customerId) {
    return read(m -> m.listComplaintsByCustomer(tenantId, customerId).stream()
        .map(OperationsConverter::toDomain).toList());
  }

  @Override
  public void save(Complaint complaint) {
    write(m -> {
      var existing = m.findComplaintById(complaint.tenantId, complaint.id);
      if (existing == null) {
        return m.insertComplaint(OperationsConverter.toEntity(complaint));
      }
      int updated = m.updateComplaint(OperationsConverter.toEntity(complaint));
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return updated;
    });
  }

  @Override
  public Optional<HandoverOperation> findHandover(long tenantId, long handoverId) {
    return read(m -> {
      var row = m.findHandoverById(tenantId, handoverId);
      if (row == null) {
        return Optional.empty();
      }
      return Optional.of(OperationsConverter.toDomain(
          row, m.listHandoverEvidence(tenantId, handoverId)));
    });
  }

  @Override
  public void save(HandoverOperation handover) {
    write(m -> {
      var existing = m.findHandoverById(handover.tenantId, handover.id);
      if (existing == null) {
        m.insertHandover(OperationsConverter.toEntity(handover));
      } else {
        int updated = m.updateHandover(OperationsConverter.toEntity(handover));
        if (updated != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      m.deleteHandoverEvidence(handover.tenantId, handover.id);
      for (HandoverOperation.Evidence evidence : handover.evidence) {
        HandoverEvidenceEntity e = new HandoverEvidenceEntity();
        e.id = ids.getAsLong();
        e.tenantId = handover.tenantId;
        e.handoverId = handover.id;
        e.evidenceType = evidence.type();
        e.evidenceValue = evidence.value();
        e.fileId = evidence.fileId();
        m.insertHandoverEvidence(e);
      }
      return 1;
    });
  }

  @Override
  public Optional<ConflictTask> findConflictTask(long tenantId, long taskId) {
    return read(m -> Optional.ofNullable(m.findConflictTaskById(tenantId, taskId))
        .map(OperationsConverter::toDomain));
  }

  @Override
  public List<ConflictTask> findOpenByResource(long tenantId, long resourceUnitId) {
    return read(m -> m.listOpenConflictTasksByResource(tenantId, resourceUnitId).stream()
        .map(OperationsConverter::toDomain).toList());
  }

  @Override
  public void save(ConflictTask conflictTask) {
    write(m -> {
      var existing = m.findConflictTaskById(conflictTask.tenantId, conflictTask.id);
      if (existing == null) {
        return m.insertConflictTask(OperationsConverter.toEntity(conflictTask));
      }
      int updated = m.updateConflictTask(OperationsConverter.toEntity(conflictTask));
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return updated;
    });
  }
}
