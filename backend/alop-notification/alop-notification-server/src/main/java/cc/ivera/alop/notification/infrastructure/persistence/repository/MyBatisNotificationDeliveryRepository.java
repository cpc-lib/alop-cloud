package cc.ivera.alop.notification.infrastructure.persistence.repository;

import cc.ivera.alop.notification.domain.delivery.NotificationDelivery;
import cc.ivera.alop.notification.domain.repository.NotificationDeliveryRepository;
import cc.ivera.alop.notification.infrastructure.persistence.converter.NotificationPersistenceConverter;
import cc.ivera.alop.notification.infrastructure.persistence.entity.NotificationDeliveryRowEntity;
import cc.ivera.alop.notification.infrastructure.persistence.mapper.NotificationMapper;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-backed implementation of {@link NotificationDeliveryRepository}.
 */
public final class MyBatisNotificationDeliveryRepository implements NotificationDeliveryRepository {

  private final SqlSessionFactory sqlSessionFactory;

  public MyBatisNotificationDeliveryRepository(SqlSessionFactory sqlSessionFactory) {
    this.sqlSessionFactory = Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
  }

  @Override
  public Optional<NotificationDelivery> findById(long tenantId, long deliveryId) {
    return findByFilter(tenantId, null, null, null, null).stream()
        .filter(d -> d.id() == deliveryId)
        .findFirst();
  }

  @Override
  public List<NotificationDelivery> findByFilter(
      long tenantId, String status, String channel, String businessType, Long businessId) {
    try (SqlSession session = sqlSessionFactory.openSession(true)) {
      List<NotificationDeliveryRowEntity> rows = session.getMapper(NotificationMapper.class)
          .listDeliveries(tenantId, status, channel, businessType, businessId);
      return rows.stream().map(NotificationPersistenceConverter::toDelivery).toList();
    }
  }
}
