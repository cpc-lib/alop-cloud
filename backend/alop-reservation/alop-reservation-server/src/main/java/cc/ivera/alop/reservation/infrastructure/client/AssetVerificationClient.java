package cc.ivera.alop.reservation.infrastructure.client;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.ErrorDefinition;
import cc.ivera.alop.framework.observability.TraceHeaderPropagator;
import cc.ivera.alop.reservation.application.service.ReservationService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Authoritative client calling {@code alop-asset} {@code POST /internal/asset/v1/reservations/verify}
 * to fetch server-verified offering prices, active conflict-group peers, resource status, and renovation guards.
 */
@FunctionalInterface
public interface AssetVerificationClient {

  ErrorDefinition ASSET_VERIFICATION_UNAVAILABLE =
      new ErrorDefinition("ASSET_VERIFICATION_UNAVAILABLE", 503, true, "Asset verification service unavailable");

  List<ReservationService.ReservationItemCmd> verifyAndEnrich(
      long tenantId, List<ReservationService.ReservationItemCmd> items);

  static AssetVerificationClient failClosed() {
    return (tenantId, items) -> {
      throw new BusinessException(ASSET_VERIFICATION_UNAVAILABLE);
    };
  }

  static AssetVerificationClient http(String baseUrl, String internalAuthToken) {
    return new HttpAssetVerificationClient(baseUrl, internalAuthToken);
  }

  final class HttpAssetVerificationClient implements AssetVerificationClient {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private final String endpointUrl;
    private final String internalAuthToken;
    private final HttpClient client;

    HttpAssetVerificationClient(String baseUrl, String internalAuthToken) {
      String cleanBase = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
      this.endpointUrl = cleanBase.isEmpty() ? "" : cleanBase + "/internal/asset/v1/reservations/verify";
      this.internalAuthToken = internalAuthToken == null ? "" : internalAuthToken.trim();
      this.client = HttpClient.newBuilder()
          .connectTimeout(Duration.ofMillis(1000))
          .build();
    }

    @Override
    public List<ReservationService.ReservationItemCmd> verifyAndEnrich(
        long tenantId, List<ReservationService.ReservationItemCmd> items) {
      if (endpointUrl.isEmpty() || internalAuthToken.isEmpty()) {
        throw new BusinessException(ASSET_VERIFICATION_UNAVAILABLE);
      }
      try {
        List<Map<String, Object>> reqItems = new ArrayList<>(items.size());
        for (ReservationService.ReservationItemCmd item : items) {
          Map<String, Object> m = new LinkedHashMap<>();
          m.put("resourceUnitId", item.resourceUnitId());
          m.put("offeringId", item.offeringId());
          m.put("startTime", item.startTime().toString());
          m.put("endTime", item.endTime().toString());
          reqItems.add(m);
        }
        String body = MAPPER.writeValueAsString(Map.of("tenantId", tenantId, "items", reqItems));
        HttpRequest.Builder reqBuilder = HttpRequest.newBuilder(URI.create(endpointUrl))
            .timeout(Duration.ofMillis(2000))
            .header("Content-Type", "application/json")
            .header("X-Tenant-Id", Long.toString(tenantId))
            .header("X-Internal-Token", internalAuthToken)
            .POST(HttpRequest.BodyPublishers.ofString(body));
        TraceHeaderPropagator.injectCurrentTrace(reqBuilder);
        HttpRequest req = reqBuilder.build();
        HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
        if (resp.statusCode() != 200) {
          if (resp.statusCode() >= 400 && resp.statusCode() < 500) {
            JsonNode err = MAPPER.readTree(resp.body());
            String code = err.path("code").asText("ASSET_REJECTED");
            String msg = err.path("message").asText("Asset rejected reservation item");
            throw new BusinessException(new ErrorDefinition(code, resp.statusCode(), false, msg));
          }
          throw new BusinessException(ASSET_VERIFICATION_UNAVAILABLE);
        }
        JsonNode root = MAPPER.readTree(resp.body());
        JsonNode verifiedArr = root.path("items");
        if (!verifiedArr.isArray() || verifiedArr.size() != items.size()) {
          throw new BusinessException(ASSET_VERIFICATION_UNAVAILABLE);
        }
        List<ReservationService.ReservationItemCmd> enriched = new ArrayList<>(items.size());
        for (int i = 0; i < items.size(); i++) {
          ReservationService.ReservationItemCmd orig = items.get(i);
          JsonNode v = verifiedArr.get(i);
          String priceRaw = v.path("authoritativePrice").asText("");
          if (priceRaw.isBlank()) {
            throw new BusinessException(ASSET_VERIFICATION_UNAVAILABLE);
          }
          BigDecimal authPrice = new BigDecimal(priceRaw);
          if (authPrice.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ASSET_VERIFICATION_UNAVAILABLE);
          }
          Set<Long> peers = new LinkedHashSet<>();
          JsonNode peerArr = v.path("conflictPeerResourceIds");
          if (peerArr.isArray()) {
            for (JsonNode p : peerArr) {
              long pid = p.asLong(0L);
              if (pid > 0 && pid != orig.resourceUnitId()) {
                peers.add(pid);
              }
            }
          }
          enriched.add(new ReservationService.ReservationItemCmd(
              orig.resourceUnitId(), orig.offeringId(), orig.startTime(), orig.endTime(),
              authPrice, Set.copyOf(peers)));
        }
        return List.copyOf(enriched);
      } catch (BusinessException ex) {
        throw ex;
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        throw new BusinessException(ASSET_VERIFICATION_UNAVAILABLE);
      } catch (Exception ex) {
        throw new BusinessException(ASSET_VERIFICATION_UNAVAILABLE);
      }
    }
  }
}
