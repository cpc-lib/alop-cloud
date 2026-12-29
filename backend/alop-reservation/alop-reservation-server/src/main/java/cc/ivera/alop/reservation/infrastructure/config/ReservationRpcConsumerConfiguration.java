package cc.ivera.alop.reservation.infrastructure.config;

import cc.ivera.alop.asset.api.rpc.AssetReservationVerifyRpcService;
import cc.ivera.alop.reservation.infrastructure.client.AssetVerificationClient;
import cc.ivera.alop.reservation.infrastructure.client.DubboAssetVerificationClient;
import org.apache.dubbo.config.annotation.DubboReference;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "alop.rpc", name = "enabled", havingValue = "true")
public class ReservationRpcConsumerConfiguration {

  @DubboReference(version = "1.0.0", group = "alop", retries = 0, timeout = 2500, check = false)
  private AssetReservationVerifyRpcService assetReservationVerifyRpcService;

  @Bean
  AssetVerificationClient dubboAssetVerificationClient() {
    return new DubboAssetVerificationClient(assetReservationVerifyRpcService);
  }
}
