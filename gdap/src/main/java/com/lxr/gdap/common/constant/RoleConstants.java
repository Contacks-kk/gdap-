package com.lxr.gdap.common.constant;

import java.util.Set;

/**
 * Organization and platform role identifiers and Spring Security authority constants.
 */
public final class RoleConstants {

    public static final String ORG_OWNER = "ORG_OWNER";
    public static final String ORG_ADMIN = "ORG_ADMIN";
    public static final String LEGAL_COUNSEL = "LEGAL_COUNSEL";
    public static final String HR_OPERATOR = "HR_OPERATOR";
    public static final String SEAL_CUSTODIAN = "SEAL_CUSTODIAN";
    public static final String EMPLOYEE = "EMPLOYEE";
    public static final String AUDITOR = "AUDITOR";

    public static final String ADMIN_HR = "ADMIN_HR";
    public static final String VERIFIER = "VERIFIER";
    public static final String ROLE_PREFIX = "ROLE_";

    public static final Set<String> SYSTEM_ORG_ROLES = Set.of(
            ORG_OWNER,
            ORG_ADMIN,
            LEGAL_COUNSEL,
            HR_OPERATOR,
            SEAL_CUSTODIAN,
            EMPLOYEE,
            AUDITOR
    );

    public static final Set<String> VALID_ROLES = Set.of(
            ORG_OWNER,
            ORG_ADMIN,
            LEGAL_COUNSEL,
            HR_OPERATOR,
            SEAL_CUSTODIAN,
            EMPLOYEE,
            AUDITOR,
            ADMIN_HR,
            VERIFIER
    );

    /**
     * Prevent instantiation of constants utility class.
     */
    private RoleConstants() {
    }
}
