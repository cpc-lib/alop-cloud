package com.company.alop.reservation.api.client;

import com.company.alop.reservation.api.dto.AvailabilityCheckDto;
import com.company.alop.reservation.api.dto.ReservationDto;
import java.time.Instant;
import java.util.Optional;

/** Cross-service query contract exposed by alop-reservation. */
public interface ReservationQueryClient {

  Optional<ReservationDto> findById(long tenantId, long reservationId);

  AvailabilityCheckDto checkAvailability(
      long tenantId, long resourceUnitId, Instant startTime, Instant endTime);
}
