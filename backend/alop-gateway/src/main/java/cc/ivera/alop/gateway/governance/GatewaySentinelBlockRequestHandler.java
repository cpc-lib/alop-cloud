package cc.ivera.alop.gateway.governance;

import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import com.alibaba.csp.sentinel.adapter.gateway.sc.callback.BlockRequestHandler;
import com.alibaba.csp.sentinel.slots.block.authority.AuthorityException;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeException;
import com.alibaba.csp.sentinel.slots.block.flow.FlowException;
import com.alibaba.csp.sentinel.slots.block.flow.param.ParamFlowException;
import com.alibaba.csp.sentinel.slots.system.SystemBlockException;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.server.ServerResponse;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Fail-closed WebFlux Sentinel block handler for {@code alop-gateway}.
 *
 * <p>Returns the standard ALOP {@link ApiEnvelope} JSON response with HTTP 429/503/403,
 * preserves {@code X-Trace-Id}, and increments {@code alop.sentinel.gateway.blocked}.
 */
public class GatewaySentinelBlockRequestHandler implements BlockRequestHandler {

  private final MeterRegistry meterRegistry;

  public GatewaySentinelBlockRequestHandler(MeterRegistry meterRegistry) {
    this.meterRegistry = meterRegistry;
  }

  @Override
  public Mono<ServerResponse> handleRequest(ServerWebExchange exchange, Throwable ex) {
    String traceHeader = exchange == null ? null : exchange.getRequest().getHeaders().getFirst("X-Trace-Id");
    String traceId = (traceHeader != null && !traceHeader.isBlank())
        ? traceHeader.trim() : UUID.randomUUID().toString();
    String path = exchange == null ? "unknown" : exchange.getRequest().getPath().value();

    int status;
    String code;
    String message;
    String kind;
    if (ex instanceof FlowException || ex instanceof ParamFlowException) {
      status = CommonErrors.RATE_LIMITED.httpStatus();
      code = CommonErrors.RATE_LIMITED.code();
      message = CommonErrors.RATE_LIMITED.message();
      kind = "flow";
    } else if (ex instanceof DegradeException || ex instanceof SystemBlockException) {
      status = CommonErrors.SERVICE_DEGRADED.httpStatus();
      code = CommonErrors.SERVICE_DEGRADED.code();
      message = CommonErrors.SERVICE_DEGRADED.message();
      kind = ex instanceof DegradeException ? "degrade" : "system";
    } else if (ex instanceof AuthorityException) {
      status = HttpStatus.FORBIDDEN.value();
      code = "SENTINEL_AUTHORITY_DENIED";
      message = "请求来源无访问权限";
      kind = "authority";
    } else {
      status = CommonErrors.RATE_LIMITED.httpStatus();
      code = CommonErrors.RATE_LIMITED.code();
      message = CommonErrors.RATE_LIMITED.message();
      kind = "other";
    }

    if (meterRegistry != null) {
      meterRegistry.counter(
          "alop.sentinel.gateway.blocked",
          "kind", kind,
          "path", path).increment();
    }

    ApiEnvelope<Void> body = ApiEnvelope.error(code, message, traceId);
    return ServerResponse.status(status)
        .contentType(MediaType.APPLICATION_JSON)
        .header("X-Trace-Id", traceId)
        .bodyValue(body);
  }
}
