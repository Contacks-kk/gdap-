package com.lxr.gdap.common.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marker annotation for recording AOP-based operation audit logs.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface AuditOperation {

    /**
     * Business module name recorded in audit logs.
     */
    String module();

    /**
     * Specific action description recorded in audit logs.
     */
    String action();
}
