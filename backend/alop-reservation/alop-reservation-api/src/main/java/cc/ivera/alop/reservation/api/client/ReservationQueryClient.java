package cc.ivera.alop.reservation.api.client;

import cc.ivera.alop.reservation.api.dto.AvailabilityCheckDto;
import cc.ivera.alop.reservation.api.dto.ReservationDto;
import java.time.Instant;
import java.util.Optional;

/** Cross-service query contract exposed by alop-reservation. */
public interface ReservationQueryClient {

  Optional<ReservationDto> findById(long tenantId, long reservationId);

  AvailabilityCheckDto checkAvailability(
      long tenantId, long resourceUnitId, Instant startTime, Instant endTime);
}
