package com.company.alop.notification.api.dto;

import java.util.Map;

/**
 * Request DTO to preview a versioned notification template with variables.
 */
public record TemplatePreviewRequestDto(
    long tenantId,
    String templateCode,
    String channel,
    Map<String, Object> variables) {

  public TemplatePreviewRequestDto {
    variables = variables == null ? Map.of() : Map.copyOf(variables);
  }
}
