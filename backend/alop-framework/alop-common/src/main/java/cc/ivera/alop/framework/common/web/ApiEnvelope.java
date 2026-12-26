package cc.ivera.alop.framework.common.web;

/**
 * Strongly-typed HTTP response envelope shared across ALOP Cloud controllers.
 *
 * <p>Preserves the existing {@code {"code":"0","message":"success","data":...,"traceId":"..."}}
 * wire contract without requiring untyped {@code Map<String, Object>} containers.
 */
public record ApiEnvelope<T>(String code, String message, T data, String traceId) {

  public static final String OK_CODE = "0";
  public static final String OK_MESSAGE = "success";

  public static <T> ApiEnvelope<T> ok(T data, String traceId) {
    return new ApiEnvelope<>(OK_CODE, OK_MESSAGE, data, traceId);
  }

  public static <T> ApiEnvelope<T> error(String code, String message, String traceId) {
    return new ApiEnvelope<>(code, message, null, traceId);
  }
}
