package com.company.alop.crm.infrastructure.persistence.mapper;

import com.company.alop.crm.infrastructure.persistence.entity.CrmActivityEntity;
import com.company.alop.crm.infrastructure.persistence.entity.CrmTaskEntity;
import com.company.alop.crm.infrastructure.persistence.entity.CustomerEntity;
import com.company.alop.crm.infrastructure.persistence.entity.CustomerMergeRecordEntity;
import com.company.alop.crm.infrastructure.persistence.entity.LeadEntity;
import com.company.alop.crm.infrastructure.persistence.entity.OpportunityEntity;
import com.company.alop.crm.infrastructure.persistence.entity.OpportunityStageHistoryEntity;
import com.company.alop.crm.infrastructure.persistence.entity.OwnershipHistoryEntity;
import com.company.alop.crm.infrastructure.persistence.entity.QuotationEntity;
import com.company.alop.crm.infrastructure.persistence.entity.QuotationItemEntity;
import com.company.alop.crm.infrastructure.persistence.entity.QuotationVersionEntity;
import com.company.alop.crm.infrastructure.persistence.entity.ViewingEntity;
import java.util.List;
import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for CRM domain aggregates. */
public interface CrmDomainMapper {

  int insertLead(LeadEntity entity);
  int updateLead(LeadEntity entity);
  LeadEntity findLeadById(@Param("tenantId") long tenantId, @Param("id") long id);
  LeadEntity findLeadByNo(@Param("tenantId") long tenantId, @Param("leadNo") String leadNo);
  List<LeadEntity> listLeadsByOwner(
      @Param("tenantId") long tenantId, @Param("ownerUserId") long ownerUserId);

  int insertCustomer(CustomerEntity entity);
  int updateCustomer(CustomerEntity entity);
  CustomerEntity findCustomerById(@Param("tenantId") long tenantId, @Param("id") long id);
  CustomerEntity findCustomerByNo(
      @Param("tenantId") long tenantId, @Param("customerNo") String customerNo);
  List<CustomerEntity> listCustomersByOwner(
      @Param("tenantId") long tenantId, @Param("ownerUserId") long ownerUserId);
  int insertOwnershipHistory(OwnershipHistoryEntity entity);
  List<OwnershipHistoryEntity> listOwnershipHistory(
      @Param("tenantId") long tenantId, @Param("customerId") long customerId);
  int insertMergeRecord(CustomerMergeRecordEntity entity);
  List<CustomerMergeRecordEntity> listMergeRecords(
      @Param("tenantId") long tenantId, @Param("sourceCustomerId") long sourceCustomerId);

  int insertOpportunity(OpportunityEntity entity);
  int updateOpportunity(OpportunityEntity entity);
  OpportunityEntity findOpportunityById(
      @Param("tenantId") long tenantId, @Param("id") long id);
  List<OpportunityEntity> listOpportunitiesByCustomer(
      @Param("tenantId") long tenantId, @Param("customerId") long customerId);
  int insertStageHistory(OpportunityStageHistoryEntity entity);
  List<OpportunityStageHistoryEntity> listStageHistory(
      @Param("tenantId") long tenantId, @Param("opportunityId") long opportunityId);

  int insertViewing(ViewingEntity entity);
  int updateViewing(ViewingEntity entity);
  ViewingEntity findViewingById(@Param("tenantId") long tenantId, @Param("id") long id);
  List<ViewingEntity> listViewingsByCustomer(
      @Param("tenantId") long tenantId, @Param("customerId") long customerId);

  int insertQuotation(QuotationEntity entity);
  int updateQuotation(QuotationEntity entity);
  QuotationEntity findQuotationById(
      @Param("tenantId") long tenantId, @Param("id") long id);
  List<QuotationEntity> listQuotationsByCustomer(
      @Param("tenantId") long tenantId, @Param("customerId") long customerId);
  List<QuotationEntity> listQuotationsByOpportunity(
      @Param("tenantId") long tenantId, @Param("opportunityId") long opportunityId);

  int insertQuotationVersion(QuotationVersionEntity entity);
  int updateQuotationVersion(QuotationVersionEntity entity);
  QuotationVersionEntity findQuotationVersionById(
      @Param("tenantId") long tenantId, @Param("id") long id);
  List<QuotationVersionEntity> listQuotationVersions(
      @Param("tenantId") long tenantId, @Param("quotationId") long quotationId);
  int insertQuotationItem(QuotationItemEntity entity);
  List<QuotationItemEntity> listQuotationItems(
      @Param("tenantId") long tenantId, @Param("quotationVersionId") long quotationVersionId);

  int insertActivity(CrmActivityEntity entity);
  List<CrmActivityEntity> listActivitiesByCustomer(
      @Param("tenantId") long tenantId, @Param("customerId") long customerId);

  int insertTask(CrmTaskEntity entity);
  int updateTask(CrmTaskEntity entity);
  CrmTaskEntity findTaskById(@Param("tenantId") long tenantId, @Param("id") long id);
  List<CrmTaskEntity> listOpenTasksByOwner(
      @Param("tenantId") long tenantId, @Param("ownerUserId") long ownerUserId);

  int countOutboxByStatus(@Param("status") String status);
}
