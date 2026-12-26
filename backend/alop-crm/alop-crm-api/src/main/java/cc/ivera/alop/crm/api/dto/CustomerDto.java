package cc.ivera.alop.crm.api.dto;

import cc.ivera.alop.crm.api.enums.CustomerStatus;

public record CustomerDto(
    long id,
    long tenantId,
    String customerNo,
    String customerType,
    String customerName,
    String email,
    Long ownerUserId,
    Long ownerTeamId,
    CustomerStatus status,
    Long mergedToCustomerId,
    int version) {}
