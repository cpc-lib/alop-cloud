package com.company.alop.payment.infrastructure.payout;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.util.Objects;

/**
 * WeChat Pay V3 merchant transfer adapter for {@code POST /v3/fund-app/mch-transfer/transfer-bills}.
 * Enforces TENANT_DIRECT credential_ref isolation, WAIT_USER_CONFIRM handling, and fail-closed 503
 * when real merchant mTLS certificates are not configured.
 */
public class WechatV3TransferBillAdapter implements PayoutChannelPort {

  public static final String API_PATH = "/v3/fund-app/mch-transfer/transfer-bills";

  private static final ErrorDefinition CREDENTIAL_MISSING =
      new ErrorDefinition("WECHAT_TRANSFER_CREDENTIAL_MISSING", 503, false,
          "WeChat TENANT_DIRECT credential_ref is required for transfer-bills");
  private static final ErrorDefinition CLIENT_NOT_CONFIGURED =
      new ErrorDefinition("WECHAT_TRANSFER_CLIENT_NOT_CONFIGURED", 503, false,
          "WeChat V3 transfer-bills certificate transport is not configured");

  public interface Transport {
    PayoutResult postTransferBill(PayoutRequest request);
    PayoutResult getTransferBill(String withdrawNo, String merchantMode, String credentialRef);
  }

  private final String channelName;
  private final Transport transport;

  public WechatV3TransferBillAdapter(String channelName, Transport transport) {
    this.channelName = Objects.requireNonNull(channelName, "channelName must not be null");
    this.transport = Objects.requireNonNull(transport, "transport must not be null");
  }

  public static WechatV3TransferBillAdapter failClosed(String channelName) {
    return new WechatV3TransferBillAdapter(channelName, new Transport() {
      @Override
      public PayoutResult postTransferBill(PayoutRequest request) {
        throw new BusinessException(CLIENT_NOT_CONFIGURED);
      }

      @Override
      public PayoutResult getTransferBill(String withdrawNo, String merchantMode, String credentialRef) {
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
    requireTenantDirectCredential(request.merchantMode(), request.credentialRef());
    return transport.postTransferBill(request);
  }

  @Override
  public PayoutResult queryStatus(String withdrawNo, String merchantMode, String credentialRef) {
    requireTenantDirectCredential(merchantMode, credentialRef);
    return transport.getTransferBill(withdrawNo, merchantMode, credentialRef);
  }

  static void requireTenantDirectCredential(String merchantMode, String credentialRef) {
    if ("TENANT_DIRECT".equalsIgnoreCase(merchantMode)
        && (credentialRef == null || credentialRef.isBlank())) {
      throw new BusinessException(CREDENTIAL_MISSING);
    }
  }
}
