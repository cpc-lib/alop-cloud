package cc.ivera.alop.framework.sentinel;

import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.framework.common.web.ApiEnvelope;
import com.alibaba.csp.sentinel.adapter.spring.webmvc_v6x.callback.BlockExceptionHandler;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.authority.AuthorityException;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeException;
import com.alibaba.csp.sentinel.slots.block.flow.FlowException;
import com.alibaba.csp.sentinel.slots.block.flow.param.ParamFlowException;
import com.alibaba.csp.sentinel.slots.system.SystemBlockException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.springframework.http.MediaType;

/**
 * Fail-closed Sentinel Web MVC block handler returning the standard ALOP {@link ApiEnvelope}
 * error response with accurate HTTP status codes (429/503/403) and Prometheus block metrics.
 *
 * <p>Never fabricates a successful response when traffic is shed or circuit-broken.
 */
public class AlopSentinelBlockExceptionHandler implements BlockExceptionHandler {

  private static final ObjectMapper MAPPER = new ObjectMapper();

  private final String serviceName;
  private final MeterRegistry meterRegistry;

  public AlopSentinelBlockExceptionHandler(String serviceName, MeterRegistry meterRegistry) {
    this.serviceName = (serviceName == null || serviceName.isBlank()) ? "alop-service" : serviceName.trim();
    this.meterRegistry = meterRegistry;
  }

  @Override
  public void handle(
      HttpServletRequest request,
      HttpServletResponse response,
      String resourceName,
      BlockException ex) throws Exception {
    String traceHeader = request == null ? null : request.getHeader("X-Trace-Id");
    String traceId = (traceHeader != null && !traceHeader.isBlank())
        ? traceHeader.trim() : UUID.randomUUID().toString();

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
      status = HttpServletResponse.SC_FORBIDDEN;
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
          "alop.sentinel.blocked",
          "service", serviceName,
          "kind", kind,
          "resource", resourceName == null ? "unknown" : resourceName).increment();
    }

    response.setStatus(status);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setHeader("X-Trace-Id", traceId);
    ApiEnvelope<Void> body = ApiEnvelope.error(code, message, traceId);
    response.getWriter().write(MAPPER.writeValueAsString(body));
  }
}
