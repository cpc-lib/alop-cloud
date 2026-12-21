package com.company.alop.framework.inbox;

import org.apache.ibatis.annotations.Param;

/** MyBatis-Plus XML mapper for the frozen {@code mq_inbox} table. */
public interface InboxMapper {

  int insertInbox(
      @Param("id") long id,
      @Param("tenantId") long tenantId,
      @Param("consumerGroup") String consumerGroup,
      @Param("eventId") String eventId,
      @Param("aggregateVersion") Long aggregateVersion);

  String selectInboxStatus(
      @Param("tenantId") long tenantId,
      @Param("consumerGroup") String consumerGroup,
      @Param("eventId") String eventId);

  int markProcessed(
      @Param("tenantId") long tenantId,
      @Param("consumerGroup") String consumerGroup,
      @Param("eventId") String eventId);
}
