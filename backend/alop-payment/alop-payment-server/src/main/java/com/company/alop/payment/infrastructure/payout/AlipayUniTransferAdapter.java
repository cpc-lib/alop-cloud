package com.company.alop.payment.infrastructure.payout;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.util.Objects;

/**
 * Alipay single transfer adapter for {@code alipay.fund.trans.uni.transfer}.
 * Enforces TENANT_DIRECT credential_ref isolation, real-name payee validation,
 * and fail-closed 503 when real app private keys/certs are not configured.
 */
public class AlipayUniTransferAdapter implements PayoutChannelPort {

  public static final String METHOD_NAME = "alipay.fund.trans.uni.transfer";

  private static final ErrorDefinition CREDENTIAL_MISSING =
      new ErrorDefinition("ALIPAY_TRANSFER_CREDENTIAL_MISSING", 503, false,
          "Alipay TENANT_DIRECT credential_ref is required for uni.transfer");
  private static final ErrorDefinition CLIENT_NOT_CONFIGURED =
      new ErrorDefinition("ALIPAY_TRANSFER_CLIENT_NOT_CONFIGURED", 503, false,
          "Alipay uni.transfer certificate transport is not configured");

  public interface Transport {
    PayoutResult executeTransfer(PayoutRequest request);
    PayoutResult queryTransfer(String withdrawNo, String merchantMode, String credentialRef);
  }

  private final String channelName;
  private final Transport transport;

  public AlipayUniTransferAdapter(String channelName, Transport transport) {
    this.channelName = Objects.requireNonNull(channelName, "channelName must not be null");
    this.transport = Objects.requireNonNull(transport, "transport must not be null");
  }

  public static AlipayUniTransferAdapter failClosed(String channelName) {
    return new AlipayUniTransferAdapter(channelName, new Transport() {
      @Override
      public PayoutResult executeTransfer(PayoutRequest request) {
        throw new BusinessException(CLIENT_NOT_CONFIGURED);
      }

      @Override
      public PayoutResult queryTransfer(String withdrawNo, String merchantMode, String credentialRef) {
        throw new BusinessException(CLIENT_NOT_CONFIGURED);
      }
    });
  }

  @Override
  public String channel() {
    return channelName;
  }

  @Override
  public PayoutResult submit(PayoutRequest request) {
    if ("TENANT_DIRECT".equalsIgnoreCase(request.merchantMode())
        && (request.credentialRef() == null || request.credentialRef().isBlank())) {
      throw new BusinessException(CREDENTIAL_MISSING);
    }
    if ("ALIPAY_TRANSFER".equalsIgnoreCase(channelName)
        && (request.payeeName() == null || request.payeeName().isBlank())) {
      throw new IllegalArgumentException("payeeName is required for Alipay real-name transfer");
    }
    return transport.executeTransfer(request);
  }

  @Override
  public PayoutResult queryStatus(String withdrawNo, String merchantMode, String credentialRef) {
    if ("TENANT_DIRECT".equalsIgnoreCase(merchantMode)
        && (credentialRef == null || credentialRef.isBlank())) {
      throw new BusinessException(CREDENTIAL_MISSING);
    }
    return transport.queryTransfer(withdrawNo, merchantMode, credentialRef);
  }
}
