package cc.ivera.alop.infra.infrastructure.persistence.mapper;

import cc.ivera.alop.infra.infrastructure.persistence.entity.SecretRefRowEntity;
import cc.ivera.alop.infra.infrastructure.persistence.entity.SystemConfigRowEntity;
import cc.ivera.alop.infra.infrastructure.persistence.entity.SystemDictRowEntity;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for system configs, dictionaries, secret references, and DB health probe. */
public interface SystemInfraMapper {

  int insertConfig(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("configKey") String configKey,
      @Param("configValue") String configValue,
      @Param("valueType") String valueType,
      @Param("updatedAt") LocalDateTime updatedAt);

  int updateConfigCas(
      @Param("tenantId") long tenantId,
      @Param("configKey") String configKey,
      @Param("configValue") String configValue,
      @Param("valueType") String valueType,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  SystemConfigRowEntity findConfig(@Param("tenantId") long tenantId, @Param("configKey") String configKey);

  List<SystemConfigRowEntity> listConfigs(@Param("tenantId") long tenantId);

  int insertDictItem(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("dictType") String dictType,
      @Param("itemCode") String itemCode,
      @Param("itemLabel") String itemLabel,
      @Param("sortOrder") int sortOrder);

  List<SystemDictRowEntity> listDictItems(
      @Param("tenantId") long tenantId,
      @Param("dictType") String dictType);

  int insertSecretRef(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("secretKey") String secretKey,
      @Param("provider") String provider,
      @Param("vaultPath") String vaultPath,
      @Param("maskedPreview") String maskedPreview,
      @Param("updatedAt") LocalDateTime updatedAt);

  int rotateSecretRefCas(
      @Param("tenantId") long tenantId,
      @Param("secretKey") String secretKey,
      @Param("vaultPath") String vaultPath,
      @Param("expectedVersion") int expectedVersion,
      @Param("updatedAt") LocalDateTime updatedAt);

  SecretRefRowEntity findSecretRef(@Param("tenantId") long tenantId, @Param("secretKey") String secretKey);

  Integer ping();
}
