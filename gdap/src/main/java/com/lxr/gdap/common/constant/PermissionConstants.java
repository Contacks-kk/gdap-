package com.lxr.gdap.common.constant;

import java.util.Set;

/**
 * Fine-grained organization RBAC permission code constants.
 */
public final class PermissionConstants {

    public static final String ORG_MANAGE = "org:manage";
    public static final String ORG_MEMBER_MANAGE = "org:member:manage";
    public static final String ORG_ROLE_ASSIGN = "org:role:assign";
    public static final String ORG_SEAL_MANAGE = "org:seal:manage";
    public static final String ORG_INVITE_CREATE = "org:invite:create";

    public static final String TEMPLATE_VIEW = "template:view";
    public static final String TEMPLATE_DRAFT = "template:draft";
    public static final String TEMPLATE_PUBLISH = "template:publish";

    public static final String CONTRACT_VIEW_ALL = "contract:view_all";
    public static final String CONTRACT_LAUNCH = "contract:launch";
    public static final String CONTRACT_AMEND = "contract:amend";
    public static final String CONTRACT_REVOKE = "contract:revoke";

    public static final String SEAL_COMPANY_STAMP = "seal:company_stamp";

    public static final String EVIDENCE_VIEW = "evidence:view";
    public static final String AUDIT_VIEW = "audit:view";
    public static final String DASHBOARD_VIEW = "dashboard:view";

    public static final Set<String> ALL_PERMISSIONS = Set.of(
            ORG_MANAGE,
            ORG_MEMBER_MANAGE,
            ORG_ROLE_ASSIGN,
            ORG_SEAL_MANAGE,
            ORG_INVITE_CREATE,
            TEMPLATE_VIEW,
            TEMPLATE_DRAFT,
            TEMPLATE_PUBLISH,
            CONTRACT_VIEW_ALL,
            CONTRACT_LAUNCH,
            CONTRACT_AMEND,
            CONTRACT_REVOKE,
            SEAL_COMPANY_STAMP,
            EVIDENCE_VIEW,
            AUDIT_VIEW,
            DASHBOARD_VIEW
    );

    /**
     * Prevent instantiation of constants utility class.
     */
    private PermissionConstants() {
    }
}
