package com.company.alop.asset.application.command;

public record PublishListingCommand(
    long tenantId,
    String listingNo,
    long resourceUnitId,
    long offeringId,
    String channel,
    String title,
    long actorUserId) {
  public PublishListingCommand {
    if (tenantId <= 0 || resourceUnitId <= 0 || offeringId <= 0 || actorUserId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    if (listingNo == null || listingNo.isBlank()) throw new IllegalArgumentException("listingNo must not be blank");
    if (channel == null || channel.isBlank()) throw new IllegalArgumentException("channel must not be blank");
    if (title == null || title.isBlank()) throw new IllegalArgumentException("title must not be blank");
    listingNo = listingNo.trim();
    channel = channel.trim();
    title = title.trim();
  }
}
