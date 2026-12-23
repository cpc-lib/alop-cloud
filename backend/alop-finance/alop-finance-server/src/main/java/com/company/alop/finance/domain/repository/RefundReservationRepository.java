package com.company.alop.finance.domain.repository;

import com.company.alop.finance.domain.refundreservation.RefundAmountReservation;
import java.util.Optional;

public interface RefundReservationRepository {

  Optional<RefundAmountReservation> findByNo(long tenantId, String reservationNo);

  Optional<RefundAmountReservation> findByRequestId(long tenantId, String refundRequestId);

  void save(RefundAmountReservation reservation);
}
