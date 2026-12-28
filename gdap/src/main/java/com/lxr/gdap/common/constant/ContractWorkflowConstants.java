package com.lxr.gdap.common.constant;

/**
 * Domain lifecycle status, membership, template, signing, amendment, invitation, and blockchain constants.
 */
public final class ContractWorkflowConstants {

    public static final String MEMBER_STATUS_ACTIVE = "ACTIVE";
    public static final String MEMBER_STATUS_LEFT = "LEFT";
    public static final String MEMBER_STATUS_SUSPENDED = "SUSPENDED";
    public static final String MEMBER_STATUS_PENDING_APPROVAL = "PENDING_APPROVAL";

    public static final String SEAL_TYPE_OFFICIAL = "OFFICIAL";
    public static final String SEAL_TYPE_CONTRACT = "CONTRACT";
    public static final String SEAL_TYPE_LEGAL_REP = "LEGAL_REP";
    public static final String SEAL_TYPE_PERSONAL_SIGN = "PERSONAL_SIGN";
    public static final String SEAL_SOURCE_UPLOAD = "UPLOAD";
    public static final String SEAL_SOURCE_HANDWRITTEN = "HANDWRITTEN";

    public static final String INVITE_TYPE_JOIN_ORG = "JOIN_ORG";
    public static final String INVITE_TYPE_JOIN_AND_SIGN = "JOIN_AND_SIGN";
    public static final String INVITE_STATUS_ACTIVE = "ACTIVE";
    public static final String INVITE_STATUS_REVOKED = "REVOKED";
    public static final String INVITE_STATUS_EXHAUSTED = "EXHAUSTED";
    public static final String INVITE_STATUS_EXPIRED = "EXPIRED";

    public static final String TEMPLATE_PUBLISH_DRAFT = "DRAFT";
    public static final String TEMPLATE_PUBLISH_PUBLISHED = "PUBLISHED";
    public static final String TEMPLATE_PUBLISH_SUPERSEDED = "SUPERSEDED";
    public static final String TEMPLATE_SOURCE_HTML = "HTML";
    public static final String TEMPLATE_SOURCE_FILE = "FILE";

    public static final String SCOPE_ORG = "ORG";
    public static final String SCOPE_PERSONAL = "PERSONAL";

    public static final String WORKSPACE_ORG = "ORG";
    public static final String WORKSPACE_PERSONAL = "PERSONAL";

    public static final String PERSONAL_INVITE_ACTIVE = "ACTIVE";
    public static final String PERSONAL_INVITE_CLAIMED = "CLAIMED";
    public static final String PERSONAL_INVITE_REVOKED = "REVOKED";
    public static final String PERSONAL_INVITE_EXPIRED = "EXPIRED";

    public static final String SIGN_FIELD_EMPLOYEE_SIGN = "EMPLOYEE_SIGN";
    public static final String SIGN_FIELD_COMPANY_SEAL = "COMPANY_SEAL";
    public static final String SIGN_FIELD_PARTY_A = "PARTY_A_SIGN";
    public static final String SIGN_FIELD_PARTY_B = "PARTY_B_SIGN";

    public static final String CONTRACT_TYPE_RENTAL = "RENTAL";
    public static final String CONTRACT_TYPE_LOAN = "LOAN";
    public static final String CONTRACT_TYPE_TRADE = "TRADE";
    public static final String CONTRACT_TYPE_SERVICE = "SERVICE";
    public static final String CONTRACT_TYPE_OTHER = "OTHER";

    public static final String AMENDMENT_TYPE_AMENDMENT = "AMENDMENT";
    public static final String AMENDMENT_TYPE_TERMINATION = "TERMINATION";

    public static final String SIGNER_ROLE_PARTY_A = "PARTY_A";
    public static final String SIGNER_ROLE_PARTY_B = "PARTY_B";

    public static final String BATCH_STATUS_DRAFT = "DRAFT";
    public static final String BATCH_STATUS_RUNNING = "RUNNING";
    public static final String BATCH_STATUS_COMPLETED = "COMPLETED";
    public static final String BATCH_STATUS_PARTIAL_FAILED = "PARTIAL_FAILED";

    public static final String CONTRACT_STATUS_DRAFT = "DRAFT";
    public static final String CONTRACT_STATUS_PENDING_SEAL = "PENDING_SEAL";
    public static final String CONTRACT_STATUS_PENDING_SIGN = "PENDING_SIGN";
    public static final String CONTRACT_STATUS_PENDING_EMPLOYEE_SIGN = "PENDING_EMPLOYEE_SIGN";
    public static final String CONTRACT_STATUS_PARTIALLY_SIGNED = "PARTIALLY_SIGNED";
    public static final String CONTRACT_STATUS_SIGNED = "SIGNED";
    public static final String CONTRACT_STATUS_ON_CHAIN = "ON_CHAIN";
    public static final String CONTRACT_STATUS_REJECTED = "REJECTED";
    public static final String CONTRACT_STATUS_REVOKED = "REVOKED";
    public static final String CONTRACT_STATUS_EXPIRED = "EXPIRED";
    public static final String CONTRACT_STATUS_UNKNOWN = "UNKNOWN";

    public static final String DEFAULT_CONTRACT_TYPE = "FIXED_TERM";
    public static final String DEFAULT_TEMPLATE_CATEGORY = "LABOR_CONTRACT";

    public static final String VERSION_TYPE_ORIGINAL = "ORIGINAL";
    public static final String VERSION_TYPE_AMENDMENT = "AMENDMENT";
    public static final String VERSION_TYPE_RENEWAL = "RENEWAL";

    public static final String VERSION_STAGE_DRAFT = "DRAFT";
    public static final String VERSION_STAGE_SEALED_PENDING_SIGN = "SEALED_PENDING_SIGN";
    public static final String VERSION_STAGE_INTERMEDIATE_SIGNED = "INTERMEDIATE_SIGNED";
    public static final String VERSION_STAGE_FINAL_SIGNED = "FINAL_SIGNED";

    public static final String AMENDMENT_DECISION_PENDING_SEAL = "PENDING_SEAL";
    public static final String AMENDMENT_DECISION_PENDING_EMPLOYEE = "PENDING_EMPLOYEE";
    public static final String AMENDMENT_DECISION_ACCEPTED = "ACCEPTED";
    public static final String AMENDMENT_DECISION_REJECTED = "REJECTED";
    public static final String AMENDMENT_DECISION_CANCELLED = "CANCELLED";

    public static final String SIGNER_ROLE_EMPLOYER = "EMPLOYER";
    public static final String SIGNER_ROLE_EMPLOYEE = "EMPLOYEE";
    public static final String SIGNER_STATUS_PENDING = "PENDING";
    public static final String SIGNER_STATUS_SIGNED = "SIGNED";
    public static final String SIGNER_STATUS_REJECTED = "REJECTED";

    public static final String TASK_TYPE_SEAL_STAMP = "SEAL_STAMP";
    public static final String TASK_TYPE_EMPLOYEE_SIGN = "EMPLOYEE_SIGN";
    public static final String TASK_TYPE_AMENDMENT_CONFIRM = "AMENDMENT_CONFIRM";

    public static final String TASK_STATUS_WAITING = "WAITING";
    public static final String TASK_STATUS_PENDING = "PENDING";
    public static final String TASK_STATUS_COMPLETED = "COMPLETED";
    public static final String TASK_STATUS_REJECTED = "REJECTED";
    public static final String TASK_STATUS_CANCELLED = "CANCELLED";
    public static final String TASK_STATUS_EXPIRED = "EXPIRED";

    public static final String SIGN_ACTION_SIGN = "SIGN";
    public static final String SIGN_ACTION_REJECT = "REJECT";
    public static final String SIGN_TYPE_AUTO_STAMP = "AUTO_STAMP";
    public static final String SIGN_TYPE_HANDWRITE = "HANDWRITE";
    public static final String SIGN_TYPE_COMPANY_SEAL = "COMPANY_SEAL";

    public static final String CHAIN_BIZ_TYPE_TEMPLATE = "TEMPLATE";
    public static final String CHAIN_BIZ_TYPE_CONTRACT = "CONTRACT";
    public static final String CHAIN_BIZ_TYPE_AMENDMENT = "AMENDMENT";

    public static final String CHAIN_STATUS_NONE = "NONE";
    public static final String CHAIN_STATUS_PENDING = "PENDING";
    public static final String CHAIN_STATUS_CONFIRMED = "CONFIRMED";
    public static final String CHAIN_STATUS_FAILED = "FAILED";
    public static final String CHAIN_MODE_LOCAL = "LOCAL";
    public static final String CHAIN_MODE_FISCO = "FISCO";

    public static final String VERIFY_TARGET_CONTRACT = "CONTRACT";
    public static final String VERIFY_TARGET_TEMPLATE = "TEMPLATE";
    public static final String VERIFY_SOURCE_UPLOAD_FILE = "UPLOAD_FILE";
    public static final String VERIFY_RESULT_MATCHED = "MATCHED";
    public static final String VERIFY_RESULT_TAMPERED = "TAMPERED";
    public static final String VERIFY_RESULT_NOT_FOUND = "NOT_FOUND";
    public static final String VERIFY_RESULT_CHAIN_MISMATCH = "CHAIN_MISMATCH";

    public static final String NOTIFY_BIZ_SIGN_TASK = "SIGN_TASK";
    public static final String NOTIFY_BIZ_SEAL_PENDING = "SEAL_PENDING";
    public static final String NOTIFY_BIZ_CONTRACT_SIGNED = "CONTRACT_SIGNED";
    public static final String NOTIFY_BIZ_CONTRACT_ON_CHAIN = "CONTRACT_ON_CHAIN";
    public static final String NOTIFY_BIZ_TEMPLATE_PUBLISHED = "TEMPLATE_PUBLISHED";
    public static final String NOTIFY_BIZ_AMENDMENT = "AMENDMENT";
    public static final String NOTIFY_BIZ_INVITATION = "INVITATION";
    public static final String NOTIFY_BIZ_ORG_JOIN_REQUEST = "ORG_JOIN_REQUEST";
    public static final String NOTIFY_BIZ_MEMBER_CHANGE = "MEMBER_CHANGE";

    /**
     * Prevent instantiation of constants utility class.
     */
    private ContractWorkflowConstants() {
    }
}
