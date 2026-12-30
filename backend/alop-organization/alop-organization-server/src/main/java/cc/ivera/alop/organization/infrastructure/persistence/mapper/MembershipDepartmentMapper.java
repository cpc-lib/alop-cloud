package cc.ivera.alop.organization.infrastructure.persistence.mapper;

import cc.ivera.alop.organization.infrastructure.persistence.entity.MembershipDepartmentRowEntity;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis XML mapper for membership_department_rel (zero untyped Map). */
public interface MembershipDepartmentMapper {

  List<MembershipDepartmentRowEntity> listActiveByTenant(@Param("tenantId") long tenantId);

  List<MembershipDepartmentRowEntity> listActiveByMembership(
      @Param("tenantId") long tenantId,
      @Param("membershipId") long membershipId);

  List<MembershipDepartmentRowEntity> listActiveByOrg(
      @Param("tenantId") long tenantId,
      @Param("orgId") long orgId);

  int deleteByMembership(
      @Param("tenantId") long tenantId,
      @Param("membershipId") long membershipId);

  int insert(MembershipDepartmentRowEntity entity);

  Long findGuardVersion(
      @Param("tenantId") long tenantId,
      @Param("membershipId") long membershipId);

  int insertGuardIgnore(
      @Param("tenantId") long tenantId,
      @Param("membershipId") long membershipId,
      @Param("updatedAt") java.time.LocalDateTime updatedAt);

  int bumpGuardVersionCas(
      @Param("tenantId") long tenantId,
      @Param("membershipId") long membershipId,
      @Param("expectedVersion") long expectedVersion,
      @Param("updatedAt") java.time.LocalDateTime updatedAt);
}
