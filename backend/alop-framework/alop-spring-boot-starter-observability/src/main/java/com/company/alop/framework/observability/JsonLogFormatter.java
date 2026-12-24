package com.company.alop.framework.observability;

import java.time.Instant;
import java.util.Objects;

/**
 * Formats single-line JSON log records aligned with ALOP ELK index templates.
 * Automatically escapes JSON control characters and masks sensitive values via
 * {@link LogMaskingUtil}.
 */
public final class JsonLogFormatter {

  private JsonLogFormatter() {}

  public static String format(
      Instant timestamp,
      String level,
      String service,
      String env,
      TraceContext traceContext,
      String threadName,
      String loggerName,
      String message) {
    Objects.requireNonNull(timestamp, "timestamp must not be null");
    StringBuilder sb = new StringBuilder(256);
    sb.append("{\"timestamp\":\"").append(timestamp).append('"');
    appendField(sb, "level", level == null ? "INFO" : level);
    appendField(sb, "service", service == null ? "alop-unknown" : service);
    appendField(sb, "env", env == null ? "local" : env);
    if (traceContext != null) {
      appendField(sb, "traceId", traceContext.traceId());
      appendField(sb, "spanId", traceContext.spanId());
      if (traceContext.tenantId() != null) {
        sb.append(",\"tenantId\":").append(traceContext.tenantId());
      }
    }
    appendField(sb, "thread", threadName == null ? Thread.currentThread().getName() : threadName);
    appendField(sb, "logger", loggerName == null ? "" : loggerName);
    appendField(sb, "message", LogMaskingUtil.mask(message == null ? "" : message));
    sb.append('}');
    return sb.toString();
  }

  private static void appendField(StringBuilder sb, String key, String value) {
    sb.append(",\"").append(key).append("\":\"").append(escapeJson(value)).append('"');
  }

  private static String escapeJson(String value) {
    StringBuilder out = new StringBuilder(value.length() + 8);
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      switch (c) {
        case '"' -> out.append("\\\"");
        case '\\' -> out.append("\\\\");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> {
          if (c < 0x20) {
            out.append(String.format("\\u%04x", (int) c));
          } else {
            out.append(c);
          }
        }
      }
    }
    return out.toString();
  }
}
