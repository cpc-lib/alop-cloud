package com.company.alop.operations.application.saga;

/** Port for blocking and releasing resource schedule during renovation. */
public interface ScheduleBlockPort {

  enum Outcome { BLOCKED, CONFLICT, UNKNOWN }

  Outcome block(long tenantId, long resourceUnitId, long sourceId, String sourceType);

  Outcome release(long tenantId, long resourceUnitId, long sourceId);
}
