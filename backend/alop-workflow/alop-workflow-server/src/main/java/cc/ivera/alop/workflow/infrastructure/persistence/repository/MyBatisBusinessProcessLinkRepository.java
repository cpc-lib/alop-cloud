package cc.ivera.alop.workflow.infrastructure.persistence.repository;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.workflow.domain.businessprocesslink.BusinessProcessLink;
import cc.ivera.alop.workflow.domain.repository.BusinessProcessLinkRepository;
import cc.ivera.alop.workflow.infrastructure.persistence.converter.WorkflowPersistenceConverter;
import cc.ivera.alop.workflow.infrastructure.persistence.entity.WorkflowInstanceEntity;
import cc.ivera.alop.workflow.infrastructure.persistence.entity.WorkflowInstanceRowEntity;
import cc.ivera.alop.workflow.infrastructure.persistence.mapper.WorkflowDomainMapper;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-Plus repository implementation for {@link BusinessProcessLink} using optimistic CAS
 * updates on {@code workflow_instance} (zero row locks).
 */
public final class MyBatisBusinessProcessLinkRepository implements BusinessProcessLinkRepository {

    private final SqlSessionFactory sqlSessionFactory;

    public MyBatisBusinessProcessLinkRepository(SqlSessionFactory sqlSessionFactory) {
        this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    }

    @Override
    public BusinessProcessLink save(BusinessProcessLink link) {
        Objects.requireNonNull(link, "link must not be null");
        WorkflowInstanceEntity entity = WorkflowPersistenceConverter.toEntity(link);
        try (SqlSession session = sqlSessionFactory.openSession(false)) {
            WorkflowDomainMapper mapper = session.getMapper(WorkflowDomainMapper.class);
            try {
                WorkflowInstanceRowEntity existing = mapper.findInstanceById(entity.tenantId(), entity.id());
                if (existing == null) {
                    mapper.insertInstance(
                            entity.id(),
                            entity.tenantId(),
                            entity.instanceId(),
                            entity.processKey(),
                            entity.processVersion(),
                            entity.businessType(),
                            entity.businessId(),
                            entity.starterId(),
                            entity.status(),
                            entity.variablesJson(),
                            entity.version(),
                            entity.startedAt(),
                            entity.completedAt());
                } else {
                    int expectedVersion = Math.max(0, entity.version() - 1);
                    int updated = mapper.updateInstanceCas(
                            entity.status(),
                            entity.completedAt(),
                            entity.id(),
                            entity.tenantId(),
                            expectedVersion);
                    if (updated != 1) {
                        throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
                    }
                }
                session.commit();
            } catch (RuntimeException ex) {
                session.rollback();
                throw ex;
            }
        }
        return link;
    }

    @Override
    public Optional<BusinessProcessLink> findById(long tenantId, long id) {
        try (SqlSession session = sqlSessionFactory.openSession(true)) {
            WorkflowInstanceRowEntity row = session.getMapper(WorkflowDomainMapper.class).findInstanceById(tenantId, id);
            return row == null ? Optional.empty() : Optional.of(WorkflowPersistenceConverter.fromInstanceRow(row));
        }
    }

    @Override
    public Optional<BusinessProcessLink> findByInstanceId(long tenantId, String instanceId) {
        if (instanceId == null || instanceId.isBlank()) {
            return Optional.empty();
        }
        try (SqlSession session = sqlSessionFactory.openSession(true)) {
            WorkflowInstanceRowEntity row = session.getMapper(WorkflowDomainMapper.class)
                    .findInstanceByInstanceId(tenantId, instanceId.trim());
            return row == null ? Optional.empty() : Optional.of(WorkflowPersistenceConverter.fromInstanceRow(row));
        }
    }

    @Override
    public Optional<BusinessProcessLink> findByBusiness(long tenantId, String businessType, long businessId) {
        try (SqlSession session = sqlSessionFactory.openSession(true)) {
            WorkflowInstanceRowEntity row = session.getMapper(WorkflowDomainMapper.class)
                    .findInstanceByBusiness(tenantId, businessType, businessId);
            return row == null ? Optional.empty() : Optional.of(WorkflowPersistenceConverter.fromInstanceRow(row));
        }
    }
}
