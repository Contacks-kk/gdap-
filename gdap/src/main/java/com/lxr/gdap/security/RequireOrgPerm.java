package com.lxr.gdap.security;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Enforce organization context, active membership, and fine-grained permission codes on controller or service methods.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequireOrgPerm {

    /**
     * Required permission codes (empty means any valid member passing membership check is allowed).
     */
    String[] value() default {};

    /**
     * Require all listed permissions when true, or any one permission when false.
     */
    boolean requireAll() default false;

    /**
     * Require a valid X-Org-Id header and membership record.
     */
    boolean requireOrg() default true;

    /**
     * Allow LEFT historical members read access (used strictly for personal archived contracts).
     */
    boolean allowHistoricalRead() default false;
}
