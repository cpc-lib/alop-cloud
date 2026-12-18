package com.company.alop.framework.datascope;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares required RBAC permission codes (aligned with {@code permissions.yaml}) on a
 * Spring MVC controller or handler method. Enforced fail-closed by {@link PermissionDataScopeInterceptor}.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface RequirePermission {

  String[] value();

  Logical logical() default Logical.ALL;
}
