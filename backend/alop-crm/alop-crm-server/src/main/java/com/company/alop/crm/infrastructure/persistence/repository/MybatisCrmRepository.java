package com.company.alop.crm.infrastructure.persistence.repository;

import com.company.alop.crm.domain.activity.CrmActivity;
import com.company.alop.crm.domain.assignment.OwnershipHistory;
import com.company.alop.crm.domain.customer.Customer;
import com.company.alop.crm.domain.customer.CustomerMergeRecord;
import com.company.alop.crm.domain.lead.Lead;
import com.company.alop.crm.domain.opportunity.Opportunity;
import com.company.alop.crm.domain.opportunity.OpportunityStageHistory;
import com.company.alop.crm.domain.quotation.Quotation;
import com.company.alop.crm.domain.quotation.QuotationItem;
import com.company.alop.crm.domain.quotation.QuotationVersion;
import com.company.alop.crm.domain.repository.ActivityRepository;
import com.company.alop.crm.domain.repository.CustomerRepository;
import com.company.alop.crm.domain.repository.LeadRepository;
import com.company.alop.crm.domain.repository.OpportunityRepository;
import com.company.alop.crm.domain.repository.QuotationRepository;
import com.company.alop.crm.domain.repository.TaskRepository;
import com.company.alop.crm.domain.repository.ViewingRepository;
import com.company.alop.crm.domain.task.CrmTask;
import com.company.alop.crm.domain.viewing.Viewing;
import com.company.alop.crm.infrastructure.persistence.converter.CrmConverter;
import com.company.alop.crm.infrastructure.persistence.entity.CrmActivityEntity;
import com.company.alop.crm.infrastructure.persistence.entity.CustomerMergeRecordEntity;
import com.company.alop.crm.infrastructure.persistence.entity.OpportunityStageHistoryEntity;
import com.company.alop.crm.infrastructure.persistence.entity.OwnershipHistoryEntity;
import com.company.alop.crm.infrastructure.persistence.mapper.CrmDomainMapper;
import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.mybatis.MybatisSqlSessionFactoryHelper;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus + XML persistence adapter for CRM domain repositories. */
public class MybatisCrmRepository implements LeadRepository, CustomerRepository,
    OpportunityRepository, ViewingRepository, QuotationRepository, ActivityRepository,
    TaskRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MybatisCrmRepository(DataSource dataSource, LongSupplier ids) {
    this(MybatisSqlSessionFactoryHelper.build(
        Objects.requireNonNull(dataSource, "dataSource must not be null"),
        List.of(CrmDomainMapper.class), List.of("mapper/CrmDomainMapper.xml")));
  }

  public MybatisCrmRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  private <T> T read(Function<CrmDomainMapper, T> fn) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      return fn.apply(session.getMapper(CrmDomainMapper.class));
    }
  }

  private <T> T write(Function<CrmDomainMapper, T> fn) {
    try (SqlSession session = sqlSessionFactory.openSession(false)) {
      try {
        T result = fn.apply(session.getMapper(CrmDomainMapper.class));
        session.commit();
        return result;
      } catch (RuntimeException | Error ex) {
        session.rollback();
        throw ex;
      }
    }
  }

  @Override
  public Optional<Lead> findLead(long tenantId, long leadId) {
    return read(m -> Optional.ofNullable(m.findLeadById(tenantId, leadId)).map(CrmConverter::toDomain));
  }

  @Override
  public Optional<Lead> findByLeadNo(long tenantId, String leadNo) {
    return read(m -> Optional.ofNullable(m.findLeadByNo(tenantId, leadNo)).map(CrmConverter::toDomain));
  }

  @Override
  public List<Lead> findLeadsByOwner(long tenantId, long ownerUserId) {
    return read(m -> m.listLeadsByOwner(tenantId, ownerUserId).stream()
        .map(CrmConverter::toDomain).toList());
  }

  @Override
  public void save(Lead lead) {
    write(m -> {
      if (m.findLeadById(lead.tenantId, lead.id) == null) {
        return m.insertLead(CrmConverter.toEntity(lead));
      }
      int updated = m.updateLead(CrmConverter.toEntity(lead));
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return updated;
    });
  }

  @Override
  public Optional<Customer> findCustomer(long tenantId, long customerId) {
    return read(m -> Optional.ofNullable(m.findCustomerById(tenantId, customerId))
        .map(CrmConverter::toDomain));
  }

  @Override
  public Optional<Customer> findCustomerByNo(long tenantId, String customerNo) {
    return read(m -> Optional.ofNullable(m.findCustomerByNo(tenantId, customerNo))
        .map(CrmConverter::toDomain));
  }

  @Override
  public List<Customer> findCustomersByOwner(long tenantId, long ownerUserId) {
    return read(m -> m.listCustomersByOwner(tenantId, ownerUserId).stream()
        .map(CrmConverter::toDomain).toList());
  }

  @Override
  public void save(Customer customer) {
    write(m -> {
      if (m.findCustomerById(customer.tenantId, customer.id) == null) {
        return m.insertCustomer(CrmConverter.toEntity(customer));
      }
      int updated = m.updateCustomer(CrmConverter.toEntity(customer));
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return updated;
    });
  }

  @Override
  public void appendOwnershipHistory(OwnershipHistory history) {
    OwnershipHistoryEntity e = new OwnershipHistoryEntity();
    e.id = history.id();
    e.tenantId = history.tenantId();
    e.customerId = history.customerId();
    e.oldOwnerId = history.oldOwnerId();
    e.newOwnerId = history.newOwnerId();
    e.reason = history.reason();
    e.changedBy = history.changedBy();
    e.changedAt = history.changedAt();
    write(m -> m.insertOwnershipHistory(e));
  }

  @Override
  public List<OwnershipHistory> findOwnershipHistory(long tenantId, long customerId) {
    return read(m -> m.listOwnershipHistory(tenantId, customerId).stream()
        .map(CrmConverter::toDomain).toList());
  }

  @Override
  public void appendMergeRecord(CustomerMergeRecord record) {
    CustomerMergeRecordEntity e = new CustomerMergeRecordEntity();
    e.id = record.id();
    e.tenantId = record.tenantId();
    e.sourceCustomerId = record.sourceCustomerId();
    e.targetCustomerId = record.targetCustomerId();
    e.mergeSnapshot = record.mergeSnapshot();
    e.mergedBy = record.mergedBy();
    e.mergedAt = record.mergedAt();
    write(m -> m.insertMergeRecord(e));
  }

  @Override
  public List<CustomerMergeRecord> findMergeRecords(long tenantId, long sourceCustomerId) {
    return read(m -> m.listMergeRecords(tenantId, sourceCustomerId).stream()
        .map(CrmConverter::toDomain).toList());
  }

  @Override
  public Optional<Opportunity> findOpportunity(long tenantId, long opportunityId) {
    return read(m -> Optional.ofNullable(m.findOpportunityById(tenantId, opportunityId))
        .map(CrmConverter::toDomain));
  }

  @Override
  public List<Opportunity> findOpportunitiesByCustomer(long tenantId, long customerId) {
    return read(m -> m.listOpportunitiesByCustomer(tenantId, customerId).stream()
        .map(CrmConverter::toDomain).toList());
  }

  @Override
  public void save(Opportunity opportunity) {
    write(m -> {
      if (m.findOpportunityById(opportunity.tenantId, opportunity.id) == null) {
        return m.insertOpportunity(CrmConverter.toEntity(opportunity));
      }
      int updated = m.updateOpportunity(CrmConverter.toEntity(opportunity));
      if (updated != 1) {
        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
      }
      return updated;
    });
  }

  @Override
  public void appendStageHistory(OpportunityStageHistory history) {
    OpportunityStageHistoryEntity e = new OpportunityStageHistoryEntity();
    e.id = history.id();
    e.tenantId = history.tenantId();
    e.opportunityId = history.opportunityId();
    e.fromStage = history.fromStage();
    e.toStage = history.toStage();
    e.changedBy = history.changedBy();
    e.changedAt = history.changedAt();
    e.durationSeconds = history.durationSeconds();
    e.reason = history.reason();
    write(m -> m.insertStageHistory(e));
  }

  @Override
  public List<OpportunityStageHistory> findStageHistory(long tenantId, long opportunityId) {
    return read(m -> m.listStageHistory(tenantId, opportunityId).stream()
        .map(CrmConverter::toDomain).toList());
  }

  @Override
  public Optional<Viewing> findViewing(long tenantId, long viewingId) {
    return read(m -> Optional.ofNullable(m.findViewingById(tenantId, viewingId))
        .map(CrmConverter::toDomain));
  }

  @Override
  public List<Viewing> findViewingsByCustomer(long tenantId, long customerId) {
    return read(m -> m.listViewingsByCustomer(tenantId, customerId).stream()
        .map(CrmConverter::toDomain).toList());
  }

  @Override
  public void save(Viewing viewing) {
    write(m -> {
      if (m.findViewingById(viewing.tenantId, viewing.id) == null) {
        return m.insertViewing(CrmConverter.toEntity(viewing));
      }
      return m.updateViewing(CrmConverter.toEntity(viewing));
    });
  }

  @Override
  public Optional<Quotation> findQuotation(long tenantId, long quotationId) {
    return read(m -> {
      var row = m.findQuotationById(tenantId, quotationId);
      if (row == null) {
        return Optional.empty();
      }
      List<QuotationVersion> versions = new ArrayList<>();
      for (var vRow : m.listQuotationVersions(tenantId, quotationId)) {
        List<QuotationItem> items = m.listQuotationItems(tenantId, vRow.id).stream()
            .map(CrmConverter::toDomain).toList();
        versions.add(CrmConverter.toDomain(vRow, items));
      }
      return Optional.of(CrmConverter.toDomain(row, versions));
    });
  }

  @Override
  public List<Quotation> findQuotationsByCustomer(long tenantId, long customerId) {
    return read(m -> {
      List<Quotation> list = new ArrayList<>();
      for (var row : m.listQuotationsByCustomer(tenantId, customerId)) {
        list.add(loadQuotation(m, row));
      }
      return list;
    });
  }

  @Override
  public List<Quotation> findQuotationsByOpportunity(long tenantId, long opportunityId) {
    return read(m -> {
      List<Quotation> list = new ArrayList<>();
      for (var row : m.listQuotationsByOpportunity(tenantId, opportunityId)) {
        list.add(loadQuotation(m, row));
      }
      return list;
    });
  }

  private static Quotation loadQuotation(CrmDomainMapper m, com.company.alop.crm.infrastructure.persistence.entity.QuotationEntity row) {
    List<QuotationVersion> versions = new ArrayList<>();
    for (var vRow : m.listQuotationVersions(row.tenantId, row.id)) {
      List<QuotationItem> items = m.listQuotationItems(row.tenantId, vRow.id).stream()
          .map(CrmConverter::toDomain).toList();
      versions.add(CrmConverter.toDomain(vRow, items));
    }
    return CrmConverter.toDomain(row, versions);
  }

  @Override
  public void save(Quotation quotation) {
    write(m -> {
      if (m.findQuotationById(quotation.tenantId, quotation.id) == null) {
        m.insertQuotation(CrmConverter.toEntity(quotation));
      } else {
        int updated = m.updateQuotation(CrmConverter.toEntity(quotation));
        if (updated != 1) {
          throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
      }
      for (QuotationVersion version : quotation.versions) {
        if (m.findQuotationVersionById(version.tenantId, version.id) == null) {
          m.insertQuotationVersion(CrmConverter.toEntity(version));
          for (QuotationItem item : version.items) {
            m.insertQuotationItem(CrmConverter.toEntity(item));
          }
        } else {
          m.updateQuotationVersion(CrmConverter.toEntity(version));
        }
      }
      return 1;
    });
  }

  @Override
  public void append(CrmActivity activity) {
    CrmActivityEntity e = CrmConverter.toEntity(activity);
    write(m -> m.insertActivity(e));
  }

  @Override
  public List<CrmActivity> findByCustomer(long tenantId, long customerId) {
    return read(m -> m.listActivitiesByCustomer(tenantId, customerId).stream()
        .map(CrmConverter::toDomain).toList());
  }

  @Override
  public Optional<CrmTask> findTask(long tenantId, long taskId) {
    return read(m -> Optional.ofNullable(m.findTaskById(tenantId, taskId))
        .map(CrmConverter::toDomain));
  }

  @Override
  public List<CrmTask> findOpenTasksByOwner(long tenantId, long ownerUserId) {
    return read(m -> m.listOpenTasksByOwner(tenantId, ownerUserId).stream()
        .map(CrmConverter::toDomain).toList());
  }

  @Override
  public void save(CrmTask task) {
    write(m -> {
      if (m.findTaskById(task.tenantId, task.id) == null) {
        return m.insertTask(CrmConverter.toEntity(task));
      }
      return m.updateTask(CrmConverter.toEntity(task));
    });
  }
}
