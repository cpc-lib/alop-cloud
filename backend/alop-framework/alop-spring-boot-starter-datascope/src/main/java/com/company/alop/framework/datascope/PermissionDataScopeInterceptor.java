package com.company.alop.framework.datascope;

import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.tenant.TenantContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.lang.annotation.Annotation;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.MediaType;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * Spring MVC interceptor enforcing {@link RequirePermission} (fail-closed 403) and binding
 * {@link DataScopeContext} into {@link DataScopeContextHolder} and request attribute
 * {@code alop.dataScopeContext}.
 */
public class PermissionDataScopeInterceptor implements HandlerInterceptor {

  public static final String TENANT_CONTEXT_ATTRIBUTE = "alop.tenantContext";
  public static final String PERMISSIONS_ATTRIBUTE = "alop.permissions";
  public static final String DATA_SCOPE_ATTRIBUTE = "alop.dataScope";
  public static final String ORG_ID_ATTRIBUTE = "alop.orgId";
  public static final String DATA_SCOPE_CONTEXT_ATTRIBUTE = "alop.dataScopeContext";

  private final ObjectMapper objectMapper = new ObjectMapper();

  @Override
  public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
      throws Exception {
    DataScopeContextHolder.clear();
    request.removeAttribute(DATA_SCOPE_CONTEXT_ATTRIBUTE);

    if (!(handler instanceof HandlerMethod handlerMethod)) {
      return true;
    }

    Set<String> granted = extractPermissions(request.getAttribute(PERMISSIONS_ATTRIBUTE));
    RequirePermission required = findAnnotation(handlerMethod, RequirePermission.class);
    if (required != null && !isAuthorized(required, granted)) {
      writeForbidden(request, response, "Missing required permission");
      return false;
    }

    Object rawTenantCtx = request.getAttribute(TENANT_CONTEXT_ATTRIBUTE);
    if (rawTenantCtx instanceof TenantContext tc) {
      DataScope dataScopeAnn = findAnnotation(handlerMethod, DataScope.class);
      DataScopeType fallback = dataScopeAnn != null ? dataScopeAnn.defaultScope() : DataScopeType.SELF;
      String resourceType = dataScopeAnn != null ? dataScopeAnn.resourceType() : "";
      DataScopeType effectiveScope = DataScopeType.fromClaimOrDefault(
          request.getAttribute(DATA_SCOPE_ATTRIBUTE), fallback);
      Long orgId = extractOptionalLong(request.getAttribute(ORG_ID_ATTRIBUTE));

      DataScopeContext dsCtx = new DataScopeContext(
          tc.tenantId(), tc.membershipId(), tc.userId(), orgId, effectiveScope, resourceType, granted);
      DataScopeContextHolder.set(dsCtx);
      request.setAttribute(DATA_SCOPE_CONTEXT_ATTRIBUTE, dsCtx);
    }

    return true;
  }

  @Override
  public void afterCompletion(
      HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
    DataScopeContextHolder.clear();
    request.removeAttribute(DATA_SCOPE_CONTEXT_ATTRIBUTE);
  }

  private static <A extends Annotation> A findAnnotation(HandlerMethod hm, Class<A> annotationType) {
    A methodAnn = AnnotatedElementUtils.findMergedAnnotation(hm.getMethod(), annotationType);
    if (methodAnn != null) {
      return methodAnn;
    }
    return AnnotatedElementUtils.findMergedAnnotation(hm.getBeanType(), annotationType);
  }

  private static boolean isAuthorized(RequirePermission required, Set<String> granted) {
    String[] codes = required.value();
    if (codes == null || codes.length == 0) {
      return true;
    }
    if (granted.isEmpty()) {
      return false;
    }
    if (required.logical() == Logical.ANY) {
      for (String code : codes) {
        if (granted.contains(code)) {
          return true;
        }
      }
      return false;
    }
    for (String code : codes) {
      if (!granted.contains(code)) {
        return false;
      }
    }
    return true;
  }

  private static Set<String> extractPermissions(Object raw) {
    if (!(raw instanceof Collection<?> col)) {
      return Set.of();
    }
    Set<String> set = new LinkedHashSet<>();
    for (Object item : col) {
      if (item instanceof String s && !s.isBlank()) {
        set.add(s.trim());
      }
    }
    return Set.copyOf(set);
  }

  private static Long extractOptionalLong(Object raw) {
    if (raw instanceof Number n && n.longValue() > 0) {
      return n.longValue();
    }
    if (raw instanceof String s && s.matches("[1-9][0-9]*")) {
      try {
        return Long.parseLong(s);
      } catch (NumberFormatException ignored) {
        return null;
      }
    }
    return null;
  }

  private void writeForbidden(HttpServletRequest request, HttpServletResponse response, String message)
      throws IOException {
    String traceHeader = request.getHeader("X-Trace-Id");
    String traceId = (traceHeader != null && !traceHeader.isBlank())
        ? traceHeader.trim()
        : UUID.randomUUID().toString();
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", CommonErrors.TENANT_ACCESS_DENIED.code());
    body.put("message", message);
    body.put("traceId", traceId);
    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.getWriter().write(objectMapper.writeValueAsString(body));
  }
}
