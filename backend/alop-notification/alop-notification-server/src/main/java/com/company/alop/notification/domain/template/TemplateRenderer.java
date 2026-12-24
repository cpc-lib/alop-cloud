package com.company.alop.notification.domain.template;

import com.company.alop.notification.domain.dedup.NotificationDedupKey;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Pure domain template renderer supporting {@code ${var}} and {@code {{var}}} placeholders.
 * Enforces variable completeness before sending and produces a SHA-256 {@code contentHash}
 * so logs never persist rendered message bodies (DOMAIN-SPEC sections 18, 23).
 */
public final class TemplateRenderer {

  private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\$\\{([^}]+)}|\\{\\{([^}]+)}}");

  private TemplateRenderer() {}

  public record RenderedTemplate(String subject, String body, String contentHash) {}

  public static Set<String> extractVariables(String template) {
    Set<String> vars = new LinkedHashSet<>();
    if (template == null || template.isEmpty()) {
      return vars;
    }
    Matcher matcher = PLACEHOLDER_PATTERN.matcher(template);
    while (matcher.find()) {
      String name = matcher.group(1) != null ? matcher.group(1) : matcher.group(2);
      if (name != null && !name.isBlank()) {
        vars.add(name.trim());
      }
    }
    return vars;
  }

  public static RenderedTemplate render(NotificationTemplate template, Map<String, ?> variables) {
    String subject = renderText(template.subjectTemplate(), variables);
    String body = renderText(template.bodyTemplate(), variables);
    String hash = NotificationDedupKey.sha256Hex((subject == null ? "" : subject) + "\n" + (body == null ? "" : body));
    return new RenderedTemplate(subject == null ? "" : subject, body == null ? "" : body, hash);
  }

  public static String renderText(String template, Map<String, ?> variables) {
    if (template == null || template.isEmpty()) {
      return template;
    }
    Set<String> required = extractVariables(template);
    for (String name : required) {
      if (variables == null || !variables.containsKey(name) || variables.get(name) == null) {
        throw new IllegalArgumentException("Missing required template variable: " + name);
      }
    }
    String result = template;
    if (variables != null) {
      for (Map.Entry<String, ?> entry : variables.entrySet()) {
        String key = entry.getKey();
        String val = entry.getValue() == null ? "" : String.valueOf(entry.getValue());
        result = result.replace("${" + key + "}", val).replace("{{" + key + "}}", val);
      }
    }
    return result;
  }
}
