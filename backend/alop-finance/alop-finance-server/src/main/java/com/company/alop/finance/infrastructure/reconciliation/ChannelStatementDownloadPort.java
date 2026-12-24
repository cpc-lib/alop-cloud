package com.company.alop.finance.infrastructure.reconciliation;

import com.company.alop.finance.application.service.ReconciliationCenterService;
import java.time.LocalDate;
import java.util.List;

/**
 * Port for downloading official T+1 channel statements isolated per tenant merchant credential_ref.
 */
public interface ChannelStatementDownloadPort {

  String channel();

  record ChannelCredentialBinding(
      long tenantId,
      String channel,
      String merchantMode,
      String merchantId,
      String credentialRef) {}

  record DownloadedStatement(
      String channel,
      LocalDate statementDate,
      String rawCsvContent,
      String sha256Hex,
      String sourceRef,
      List<ReconciliationCenterService.StatementItemInput> items) {}

  DownloadedStatement download(ChannelCredentialBinding binding, LocalDate statementDate);
}
