package com.company.alop.asset.infrastructure.persistence.entity;

public record SpaceEntity(
    long id,
    long tenantId,
    long assetId,
    Long parentSpaceId,
    String spaceCode,
    String spaceName,
    String spaceType,
    int levelNo,
    String status) {
}
