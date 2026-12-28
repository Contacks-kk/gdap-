-- =============================================================================
-- GDAP - Multi-Tenant Electronic Labor Contract Signing & Trusted Evidence Platform
-- Database: PostgreSQL 15+
-- Domains:
--   1. Multi-Tenant Org, RBAC, Seal & Invitation (10 tables)
--   2. Template Versioning, Batch, Contract & Amendment (9 tables)
--   3. Blockchain Evidence, Verification & Audit (3 tables)
--   4. System Support (1 table)
-- Total Tables: 23
-- =============================================================================

-- -----------------------------------------------------------------------------
-- 1. Multi-Tenant Organization, RBAC, Seal & Invitation Domain (10 tables)
-- -----------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS sys_organization (
    id                          BIGSERIAL       PRIMARY KEY,
    org_name                    VARCHAR(128)    NOT NULL,
    unified_social_credit_code  VARCHAR(32)     NOT NULL UNIQUE,
    legal_representative        VARCHAR(64)     NOT NULL,
    owner_user_id               BIGINT          NULL,
    contact_phone               VARCHAR(32),
    contact_email               VARCHAR(128),
    address                     VARCHAR(255),
    logo_object_key             VARCHAR(512),
    status                      SMALLINT        NOT NULL DEFAULT 1,
    created_at                  TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at                  TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted                     SMALLINT        NOT NULL DEFAULT 0,
    CONSTRAINT chk_sys_org_status CHECK (status IN (0, 1))
);

COMMENT ON TABLE sys_organization IS 'SaaS enterprise / organization tenant table';
COMMENT ON COLUMN sys_organization.status IS '1=ACTIVE, 0=DISABLED';

CREATE TABLE IF NOT EXISTS sys_department (
    id              BIGSERIAL       PRIMARY KEY,
    org_id          BIGINT          NOT NULL REFERENCES sys_organization(id),
    parent_id       BIGINT          NULL REFERENCES sys_department(id),
    dept_name       VARCHAR(64)     NOT NULL,
    dept_code       VARCHAR(64)     NOT NULL,
    leader_name     VARCHAR(64),
    sort_order      INTEGER         NOT NULL DEFAULT 0,
    status          SMALLINT        NOT NULL DEFAULT 1,
    created_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted         SMALLINT        NOT NULL DEFAULT 0,
    CONSTRAINT uk_sys_department_org_code UNIQUE (org_id, dept_code)
);

COMMENT ON TABLE sys_department IS 'Organization department hierarchy table';
CREATE INDEX IF NOT EXISTS idx_sys_department_org ON sys_department(org_id);
CREATE INDEX IF NOT EXISTS idx_sys_department_parent ON sys_department(parent_id);

CREATE TABLE IF NOT EXISTS sys_user (
    id                      BIGSERIAL       PRIMARY KEY,
    username                VARCHAR(64)     NOT NULL UNIQUE,
    password_hash           VARCHAR(128)    NOT NULL,
    real_name               VARCHAR(64)     NOT NULL,
    phone                   VARCHAR(32),
    email                   VARCHAR(128),
    id_card_hash            VARCHAR(64),
    avatar_object_key       VARCHAR(512),
    signature_image_path    VARCHAR(512),
    default_org_id          BIGINT          NULL REFERENCES sys_organization(id),
    default_workspace_type  VARCHAR(16)     NOT NULL DEFAULT 'ORG',
    last_active_org_id      BIGINT          NULL REFERENCES sys_organization(id),
    is_verifier_enabled     SMALLINT        NOT NULL DEFAULT 1,
    status                  SMALLINT        NOT NULL DEFAULT 1,
    last_login_at           TIMESTAMP,
    created_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted                 SMALLINT        NOT NULL DEFAULT 0,
    CONSTRAINT chk_sys_user_status CHECK (status IN (0, 1)),
    CONSTRAINT chk_sys_user_default_workspace CHECK (default_workspace_type IN ('ORG', 'PERSONAL'))
);

COMMENT ON TABLE sys_user IS 'Global natural-person account decoupled from single organization and role';
CREATE INDEX IF NOT EXISTS idx_sys_user_phone ON sys_user(phone);
CREATE INDEX IF NOT EXISTS idx_sys_user_default_org ON sys_user(default_org_id);

-- Back-reference organization owner to global user table
DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1 FROM pg_constraint WHERE conname = 'fk_sys_org_owner_user'
    ) THEN
        ALTER TABLE sys_organization
            ADD CONSTRAINT fk_sys_org_owner_user
            FOREIGN KEY (owner_user_id) REFERENCES sys_user(id);
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS org_member (
    id              BIGSERIAL       PRIMARY KEY,
    org_id          BIGINT          NOT NULL REFERENCES sys_organization(id),
    user_id         BIGINT          NOT NULL REFERENCES sys_user(id),
    dept_id         BIGINT          NULL REFERENCES sys_department(id),
    employee_no     VARCHAR(64),
    member_status   VARCHAR(32)     NOT NULL DEFAULT 'ACTIVE',
    joined_at       TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    left_at         TIMESTAMP       NULL,
    created_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_org_member_org_user UNIQUE (org_id, user_id),
    CONSTRAINT chk_org_member_status CHECK (
        member_status IN ('ACTIVE', 'LEFT', 'SUSPENDED', 'PENDING_APPROVAL')
    )
);

COMMENT ON TABLE org_member IS 'Many-to-many membership between global users and organizations';
CREATE INDEX IF NOT EXISTS idx_org_member_user_status ON org_member(user_id, member_status);
CREATE INDEX IF NOT EXISTS idx_org_member_org_status ON org_member(org_id, member_status);
CREATE INDEX IF NOT EXISTS idx_org_member_dept ON org_member(dept_id);

CREATE TABLE IF NOT EXISTS sys_role (
    id              BIGSERIAL       PRIMARY KEY,
    org_id          BIGINT          NULL REFERENCES sys_organization(id),
    role_code       VARCHAR(64)     NOT NULL,
    role_name       VARCHAR(64)     NOT NULL,
    description     VARCHAR(255),
    is_system       SMALLINT        NOT NULL DEFAULT 0,
    status          SMALLINT        NOT NULL DEFAULT 1,
    created_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_sys_role_system CHECK (is_system IN (0, 1)),
    CONSTRAINT chk_sys_role_status CHECK (status IN (0, 1))
);

COMMENT ON TABLE sys_role IS 'Platform preset roles (org_id IS NULL) and organization custom roles';
CREATE UNIQUE INDEX IF NOT EXISTS uk_sys_role_system_code ON sys_role(role_code) WHERE org_id IS NULL;
CREATE UNIQUE INDEX IF NOT EXISTS uk_sys_role_org_code ON sys_role(org_id, role_code) WHERE org_id IS NOT NULL;

CREATE TABLE IF NOT EXISTS sys_permission (
    id              BIGSERIAL       PRIMARY KEY,
    perm_code       VARCHAR(64)     NOT NULL UNIQUE,
    perm_name       VARCHAR(64)     NOT NULL,
    module_name     VARCHAR(32)     NOT NULL,
    description     VARCHAR(255),
    created_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE sys_permission IS 'Fine-grained RBAC permission code dictionary';

CREATE TABLE IF NOT EXISTS sys_role_permission (
    id              BIGSERIAL       PRIMARY KEY,
    role_id         BIGINT          NOT NULL REFERENCES sys_role(id) ON DELETE CASCADE,
    permission_id   BIGINT          NOT NULL REFERENCES sys_permission(id) ON DELETE CASCADE,
    created_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_sys_role_permission UNIQUE (role_id, permission_id)
);

COMMENT ON TABLE sys_role_permission IS 'Role-to-permission assignment mapping';
CREATE INDEX IF NOT EXISTS idx_role_perm_role ON sys_role_permission(role_id);

CREATE TABLE IF NOT EXISTS org_member_role (
    id                      BIGSERIAL       PRIMARY KEY,
    org_id                  BIGINT          NOT NULL REFERENCES sys_organization(id),
    member_id               BIGINT          NOT NULL REFERENCES org_member(id) ON DELETE CASCADE,
    role_id                 BIGINT          NOT NULL REFERENCES sys_role(id),
    assigned_by_member_id   BIGINT          NULL REFERENCES org_member(id),
    created_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_org_member_role UNIQUE (member_id, role_id)
);

COMMENT ON TABLE org_member_role IS 'Multi-role assignments for a member within an organization';
CREATE INDEX IF NOT EXISTS idx_org_member_role_org ON org_member_role(org_id);
CREATE INDEX IF NOT EXISTS idx_org_member_role_member ON org_member_role(member_id);

CREATE TABLE IF NOT EXISTS org_seal (
    id                      BIGSERIAL       PRIMARY KEY,
    scope_type              VARCHAR(16)     NOT NULL DEFAULT 'ORG',
    org_id                  BIGINT          NULL REFERENCES sys_organization(id),
    owner_user_id           BIGINT          NULL REFERENCES sys_user(id),
    seal_name               VARCHAR(64)     NOT NULL,
    seal_type               VARCHAR(32)     NOT NULL DEFAULT 'OFFICIAL',
    source_type             VARCHAR(16)     NOT NULL DEFAULT 'UPLOAD',
    image_path              VARCHAR(512)    NOT NULL,
    custodian_member_id     BIGINT          NULL REFERENCES org_member(id),
    status                  SMALLINT        NOT NULL DEFAULT 1,
    created_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted                 SMALLINT        NOT NULL DEFAULT 0,
    CONSTRAINT chk_org_seal_type CHECK (seal_type IN ('OFFICIAL', 'CONTRACT', 'LEGAL_REP', 'PERSONAL_SIGN')),
    CONSTRAINT chk_org_seal_source_type CHECK (source_type IN ('UPLOAD', 'HANDWRITTEN')),
    CONSTRAINT chk_org_seal_scope_org CHECK (
        (scope_type = 'ORG' AND org_id IS NOT NULL)
        OR (scope_type = 'PERSONAL' AND org_id IS NULL AND owner_user_id IS NOT NULL)
    ),
    CONSTRAINT chk_org_seal_status CHECK (status IN (0, 1))
);

COMMENT ON TABLE org_seal IS 'Organization and personal electronic seals or handwritten signatures';
CREATE INDEX IF NOT EXISTS idx_org_seal_org ON org_seal(org_id);
CREATE INDEX IF NOT EXISTS idx_org_seal_scope_owner ON org_seal(scope_type, owner_user_id, created_at DESC);

-- -----------------------------------------------------------------------------
-- 2. Template Versioning, Batch, Contract & Amendment Domain (9 tables)
-- -----------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS contract_template (
    id                      BIGSERIAL       PRIMARY KEY,
    scope_type              VARCHAR(16)     NOT NULL DEFAULT 'ORG',
    org_id                  BIGINT          NULL REFERENCES sys_organization(id),
    owner_user_id           BIGINT          NULL REFERENCES sys_user(id),
    template_code           VARCHAR(64)     NOT NULL,
    template_name           VARCHAR(128)    NOT NULL,
    category                VARCHAR(64)     NOT NULL DEFAULT 'LABOR_CONTRACT',
    latest_version_no       INTEGER         NOT NULL DEFAULT 0,
    status                  SMALLINT        NOT NULL DEFAULT 1,
    created_by_member_id    BIGINT          NULL REFERENCES org_member(id),
    created_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted                 SMALLINT        NOT NULL DEFAULT 0,
    CONSTRAINT uk_contract_template_org_code UNIQUE (org_id, template_code),
    CONSTRAINT chk_contract_template_scope_org CHECK (
        (scope_type = 'ORG' AND org_id IS NOT NULL)
        OR (scope_type = 'PERSONAL' AND org_id IS NULL AND owner_user_id IS NOT NULL)
    )
);

COMMENT ON TABLE contract_template IS 'Organization-scoped or personal contract template header';
CREATE INDEX IF NOT EXISTS idx_contract_template_org ON contract_template(org_id);
CREATE UNIQUE INDEX IF NOT EXISTS uk_contract_template_personal_owner_code
    ON contract_template(owner_user_id, template_code)
    WHERE scope_type = 'PERSONAL' AND deleted = 0;
CREATE INDEX IF NOT EXISTS idx_contract_template_scope_owner
    ON contract_template(scope_type, owner_user_id, updated_at DESC);

CREATE TABLE IF NOT EXISTS contract_template_version (
    id                      BIGSERIAL       PRIMARY KEY,
    template_id             BIGINT          NOT NULL REFERENCES contract_template(id),
    scope_type              VARCHAR(16)     NOT NULL DEFAULT 'ORG',
    org_id                  BIGINT          NULL REFERENCES sys_organization(id),
    owner_user_id           BIGINT          NULL REFERENCES sys_user(id),
    version_no              INTEGER         NOT NULL,
    content_html            TEXT            NOT NULL,
    variables_schema        TEXT,
    source_type             VARCHAR(16)     NOT NULL DEFAULT 'HTML',
    source_file_name        VARCHAR(255),
    source_file_path        VARCHAR(512),
    sign_fields_json        TEXT,
    template_file_name      VARCHAR(255),
    template_file_path      VARCHAR(512),
    template_file_hash      VARCHAR(64),
    change_summary          VARCHAR(500),
    publish_status          VARCHAR(32)     NOT NULL DEFAULT 'DRAFT',
    chain_status            VARCHAR(32)     NOT NULL DEFAULT 'NONE',
    chain_evidence_id       VARCHAR(64),
    published_by_member_id  BIGINT          NULL REFERENCES org_member(id),
    published_at            TIMESTAMP,
    created_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_template_version_no UNIQUE (template_id, version_no),
    CONSTRAINT chk_template_source_type CHECK (source_type IN ('HTML', 'FILE')),
    CONSTRAINT chk_template_publish_status CHECK (publish_status IN ('DRAFT', 'PUBLISHED', 'SUPERSEDED')),
    CONSTRAINT chk_template_chain_status CHECK (chain_status IN ('NONE', 'PENDING', 'CONFIRMED', 'FAILED')),
    CONSTRAINT chk_template_ver_scope_org CHECK (
        (scope_type = 'ORG' AND org_id IS NOT NULL)
        OR (scope_type = 'PERSONAL' AND org_id IS NULL AND owner_user_id IS NOT NULL)
    )
);

COMMENT ON TABLE contract_template_version IS 'Immutable versioned snapshots of contract templates';
CREATE INDEX IF NOT EXISTS idx_template_ver_template ON contract_template_version(template_id);
CREATE INDEX IF NOT EXISTS idx_template_ver_org ON contract_template_version(org_id);
CREATE INDEX IF NOT EXISTS idx_template_ver_scope_owner ON contract_template_version(scope_type, owner_user_id);
CREATE INDEX IF NOT EXISTS idx_template_ver_hash ON contract_template_version(template_file_hash);

CREATE TABLE IF NOT EXISTS sign_batch (
    id                      BIGSERIAL       PRIMARY KEY,
    org_id                  BIGINT          NOT NULL REFERENCES sys_organization(id),
    batch_no                VARCHAR(64)     NOT NULL UNIQUE,
    template_version_id     BIGINT          NOT NULL REFERENCES contract_template_version(id),
    title                   VARCHAR(200)    NOT NULL,
    total_count             INTEGER         NOT NULL DEFAULT 0,
    completed_count         INTEGER         NOT NULL DEFAULT 0,
    status                  VARCHAR(32)     NOT NULL DEFAULT 'RUNNING',
    created_by_member_id    BIGINT          NULL REFERENCES org_member(id),
    created_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_sign_batch_status CHECK (status IN ('DRAFT', 'RUNNING', 'COMPLETED', 'PARTIAL_FAILED'))
);

COMMENT ON TABLE sign_batch IS 'Batch contract launch header grouping individual one-per-employee labor contracts';
CREATE INDEX IF NOT EXISTS idx_sign_batch_org ON sign_batch(org_id);

CREATE TABLE IF NOT EXISTS labor_contract (
    id                      BIGSERIAL       PRIMARY KEY,
    scope_type              VARCHAR(16)     NOT NULL DEFAULT 'ORG',
    org_id                  BIGINT          NULL REFERENCES sys_organization(id),
    contract_no             VARCHAR(64)     NOT NULL UNIQUE,
    title                   VARCHAR(200)    NOT NULL,
    template_id             BIGINT          NULL REFERENCES contract_template(id),
    template_version_id     BIGINT          NULL REFERENCES contract_template_version(id),
    template_version_hash   VARCHAR(64),
    sign_fields_json        TEXT,
    batch_id                BIGINT          NULL REFERENCES sign_batch(id),
    initiator_member_id     BIGINT          NULL REFERENCES org_member(id),
    initiator_id            BIGINT          NULL REFERENCES sys_user(id),
    employee_member_id      BIGINT          NULL REFERENCES org_member(id),
    employee_user_id        BIGINT          NULL REFERENCES sys_user(id),
    contract_type           VARCHAR(64)     NOT NULL DEFAULT 'FIXED_TERM',
    status                  VARCHAR(32)     NOT NULL DEFAULT 'DRAFT',
    current_version_no      INTEGER         NOT NULL DEFAULT 1,
    effective_version_id    BIGINT          NULL,
    latest_evidence_id      VARCHAR(64),
    chain_status            VARCHAR(32)     NOT NULL DEFAULT 'NONE',
    final_file_hash         VARCHAR(64),
    effective_date          DATE,
    expire_date             DATE,
    remark                  VARCHAR(500),
    created_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted                 SMALLINT        NOT NULL DEFAULT 0,
    CONSTRAINT chk_labor_contract_status CHECK (
        status IN (
            'DRAFT', 'PENDING_SEAL', 'PENDING_SIGN', 'PENDING_EMPLOYEE_SIGN',
            'PARTIALLY_SIGNED', 'SIGNED', 'ON_CHAIN', 'REJECTED', 'REVOKED', 'EXPIRED'
        )
    ),
    CONSTRAINT chk_labor_contract_chain_status CHECK (
        chain_status IN ('NONE', 'PENDING', 'CONFIRMED', 'FAILED')
    ),
    CONSTRAINT chk_labor_contract_scope_org CHECK (
        (scope_type = 'ORG' AND org_id IS NOT NULL) OR (scope_type = 'PERSONAL' AND org_id IS NULL)
    )
);

COMMENT ON TABLE labor_contract IS 'Individual labor or personal C2C contract entity';
CREATE INDEX IF NOT EXISTS idx_labor_contract_scope_initiator ON labor_contract(scope_type, initiator_id, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_labor_contract_org ON labor_contract(org_id);
CREATE INDEX IF NOT EXISTS idx_labor_contract_emp_user ON labor_contract(employee_user_id);
CREATE INDEX IF NOT EXISTS idx_labor_contract_emp_member ON labor_contract(employee_member_id);
CREATE INDEX IF NOT EXISTS idx_labor_contract_tpl_ver ON labor_contract(template_version_id);
CREATE INDEX IF NOT EXISTS idx_labor_contract_batch ON labor_contract(batch_id);
CREATE INDEX IF NOT EXISTS idx_labor_contract_status ON labor_contract(status);
CREATE INDEX IF NOT EXISTS idx_labor_contract_hash ON labor_contract(final_file_hash);

CREATE TABLE IF NOT EXISTS org_invitation (
    id                      BIGSERIAL       PRIMARY KEY,
    org_id                  BIGINT          NOT NULL REFERENCES sys_organization(id),
    invite_token            VARCHAR(64)     NOT NULL UNIQUE,
    invite_type             VARCHAR(32)     NOT NULL,
    preset_role_id          BIGINT          NULL REFERENCES sys_role(id),
    preset_dept_id          BIGINT          NULL REFERENCES sys_department(id),
    target_contract_id      BIGINT          NULL REFERENCES labor_contract(id),
    bind_phone              VARCHAR(32),
    require_approval        SMALLINT        NOT NULL DEFAULT 0,
    max_uses                INTEGER         NOT NULL DEFAULT 1,
    used_count              INTEGER         NOT NULL DEFAULT 0,
    expire_at               TIMESTAMP       NOT NULL,
    status                  VARCHAR(32)     NOT NULL DEFAULT 'ACTIVE',
    remark                  VARCHAR(255),
    created_by_member_id    BIGINT          NULL REFERENCES org_member(id),
    created_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_org_invitation_type CHECK (invite_type IN ('JOIN_ORG', 'JOIN_AND_SIGN')),
    CONSTRAINT chk_org_invitation_status CHECK (status IN ('ACTIVE', 'REVOKED', 'EXHAUSTED', 'EXPIRED')),
    CONSTRAINT chk_org_invitation_uses CHECK (max_uses >= 1 AND used_count >= 0)
);

COMMENT ON TABLE org_invitation IS 'QR/link invitation tokens for joining an organization and optionally claiming a contract';
CREATE INDEX IF NOT EXISTS idx_org_invitation_org ON org_invitation(org_id);
CREATE INDEX IF NOT EXISTS idx_org_invitation_contract ON org_invitation(target_contract_id);

CREATE TABLE IF NOT EXISTS contract_amendment (
    id                      BIGSERIAL       PRIMARY KEY,
    scope_type              VARCHAR(16)     NOT NULL DEFAULT 'ORG',
    amendment_type          VARCHAR(32)     NOT NULL DEFAULT 'AMENDMENT',
    org_id                  BIGINT          NULL REFERENCES sys_organization(id),
    contract_id             BIGINT          NOT NULL REFERENCES labor_contract(id),
    base_version_id         BIGINT          NULL,
    proposed_version_id     BIGINT          NULL,
    amendment_no            VARCHAR(64)     NOT NULL UNIQUE,
    reason                  VARCHAR(500)    NOT NULL,
    diff_summary_json       TEXT,
    proposer_member_id      BIGINT          NULL REFERENCES org_member(id),
    target_member_id        BIGINT          NULL REFERENCES org_member(id),
    target_user_id          BIGINT          NULL REFERENCES sys_user(id),
    decision                VARCHAR(32)     NOT NULL DEFAULT 'PENDING_SEAL',
    decision_comment        VARCHAR(500),
    decided_at              TIMESTAMP,
    created_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_contract_amendment_decision CHECK (
        decision IN ('PENDING_SEAL', 'PENDING_EMPLOYEE', 'ACCEPTED', 'REJECTED', 'CANCELLED')
    ),
    CONSTRAINT chk_amendment_scope_org CHECK (
        (scope_type = 'ORG' AND org_id IS NOT NULL) OR (scope_type = 'PERSONAL' AND org_id IS NULL)
    ),
    CONSTRAINT chk_amendment_type CHECK (amendment_type IN ('AMENDMENT', 'TERMINATION'))
);

COMMENT ON TABLE contract_amendment IS 'Proposed amendments to already-anchored contracts requiring employee consent';
CREATE INDEX IF NOT EXISTS idx_amendment_org ON contract_amendment(org_id);
CREATE INDEX IF NOT EXISTS idx_amendment_contract ON contract_amendment(contract_id);
CREATE INDEX IF NOT EXISTS idx_amendment_target_user ON contract_amendment(target_user_id);

CREATE TABLE IF NOT EXISTS contract_version (
    id                      BIGSERIAL       PRIMARY KEY,
    contract_id             BIGINT          NOT NULL REFERENCES labor_contract(id),
    version_no              INTEGER         NOT NULL,
    version_type            VARCHAR(32)     NOT NULL DEFAULT 'ORIGINAL',
    version_stage           VARCHAR(32)     NOT NULL,
    parent_version_id       BIGINT          NULL REFERENCES contract_version(id),
    amendment_id            BIGINT          NULL REFERENCES contract_amendment(id),
    template_version_hash   VARCHAR(64),
    file_name               VARCHAR(255)    NOT NULL,
    file_path               VARCHAR(512)    NOT NULL,
    file_size               BIGINT          NOT NULL DEFAULT 0,
    file_hash               VARCHAR(64)     NOT NULL,
    is_final                SMALLINT        NOT NULL DEFAULT 0,
    chain_status            VARCHAR(32)     NOT NULL DEFAULT 'NONE',
    chain_evidence_id       VARCHAR(64),
    created_by              BIGINT          NULL REFERENCES sys_user(id),
    created_at              TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_contract_version_no UNIQUE (contract_id, version_no),
    CONSTRAINT chk_contract_version_type CHECK (version_type IN ('ORIGINAL', 'AMENDMENT', 'RENEWAL')),
    CONSTRAINT chk_contract_version_stage CHECK (
        version_stage IN ('DRAFT', 'SEALED_PENDING_SIGN', 'INTERMEDIATE_SIGNED', 'FINAL_SIGNED')
    ),
    CONSTRAINT chk_contract_version_chain_status CHECK (
        chain_status IN ('NONE', 'PENDING', 'CONFIRMED', 'FAILED')
    )
);

COMMENT ON TABLE contract_version IS 'Append-only immutable PDF versions supporting original signing and subsequent amendments';
CREATE INDEX IF NOT EXISTS idx_contract_version_contract ON contract_version(contract_id);
CREATE INDEX IF NOT EXISTS idx_contract_version_hash ON contract_version(file_hash);
CREATE INDEX IF NOT EXISTS idx_contract_version_amendment ON contract_version(amendment_id);

-- Resolve circular foreign keys after both tables exist
DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_labor_contract_effective_version') THEN
        ALTER TABLE labor_contract
            ADD CONSTRAINT fk_labor_contract_effective_version
            FOREIGN KEY (effective_version_id) REFERENCES contract_version(id);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_amendment_base_version') THEN
        ALTER TABLE contract_amendment
            ADD CONSTRAINT fk_amendment_base_version
            FOREIGN KEY (base_version_id) REFERENCES contract_version(id);
    END IF;
    IF NOT EXISTS (SELECT 1 FROM pg_constraint WHERE conname = 'fk_amendment_proposed_version') THEN
        ALTER TABLE contract_amendment
            ADD CONSTRAINT fk_amendment_proposed_version
            FOREIGN KEY (proposed_version_id) REFERENCES contract_version(id);
    END IF;
END $$;

CREATE TABLE IF NOT EXISTS contract_signer (
    id              BIGSERIAL       PRIMARY KEY,
    contract_id     BIGINT          NOT NULL REFERENCES labor_contract(id),
    org_member_id   BIGINT          NULL REFERENCES org_member(id),
    user_id         BIGINT          NULL REFERENCES sys_user(id),
    seal_id         BIGINT          NULL REFERENCES org_seal(id),
    signer_role     VARCHAR(32)     NOT NULL,
    signer_name     VARCHAR(64)     NOT NULL,
    signer_phone    VARCHAR(32),
    sign_order      INTEGER         NOT NULL,
    sign_status     VARCHAR(32)     NOT NULL DEFAULT 'PENDING',
    sign_deadline   TIMESTAMP,
    signed_at       TIMESTAMP,
    created_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uk_contract_signer_order UNIQUE (contract_id, sign_order),
    CONSTRAINT chk_contract_signer_status CHECK (sign_status IN ('PENDING', 'SIGNED', 'REJECTED'))
);

COMMENT ON TABLE contract_signer IS 'Ordered contract signing participants (user_id/org_member_id nullable until invite claim)';
CREATE INDEX IF NOT EXISTS idx_contract_signer_contract ON contract_signer(contract_id);
CREATE INDEX IF NOT EXISTS idx_contract_signer_user ON contract_signer(user_id);
CREATE INDEX IF NOT EXISTS idx_contract_signer_member ON contract_signer(org_member_id);

CREATE TABLE IF NOT EXISTS sign_task (
    id                  BIGSERIAL       PRIMARY KEY,
    task_no             VARCHAR(64)     NOT NULL UNIQUE,
    scope_type          VARCHAR(16)     NOT NULL DEFAULT 'ORG',
    org_id              BIGINT          NULL REFERENCES sys_organization(id),
    contract_id         BIGINT          NOT NULL REFERENCES labor_contract(id),
    amendment_id        BIGINT          NULL REFERENCES contract_amendment(id),
    signer_id           BIGINT          NOT NULL REFERENCES contract_signer(id),
    task_type           VARCHAR(32)     NOT NULL DEFAULT 'EMPLOYEE_SIGN',
    assignee_member_id  BIGINT          NULL REFERENCES org_member(id),
    assignee_user_id    BIGINT          NULL REFERENCES sys_user(id),
    sign_order          INTEGER         NOT NULL,
    task_status         VARCHAR(32)     NOT NULL DEFAULT 'WAITING',
    due_at              TIMESTAMP,
    completed_at        TIMESTAMP,
    created_at          TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_sign_task_type CHECK (task_type IN ('SEAL_STAMP', 'EMPLOYEE_SIGN', 'AMENDMENT_CONFIRM')),
    CONSTRAINT chk_sign_task_status CHECK (
        task_status IN ('WAITING', 'PENDING', 'COMPLETED', 'REJECTED', 'CANCELLED', 'EXPIRED')
    ),
    CONSTRAINT chk_sign_task_scope_org CHECK (
        (scope_type = 'ORG' AND org_id IS NOT NULL) OR (scope_type = 'PERSONAL' AND org_id IS NULL)
    )
);

COMMENT ON TABLE sign_task IS 'Executable sealing, employee signing, and amendment confirmation tasks';
CREATE INDEX IF NOT EXISTS idx_sign_task_org_status ON sign_task(org_id, task_status);
CREATE INDEX IF NOT EXISTS idx_sign_task_contract ON sign_task(contract_id);
CREATE INDEX IF NOT EXISTS idx_sign_task_assignee_user ON sign_task(assignee_user_id);
CREATE INDEX IF NOT EXISTS idx_sign_task_assignee_member ON sign_task(assignee_member_id);

CREATE TABLE IF NOT EXISTS sign_record (
    id                      BIGSERIAL       PRIMARY KEY,
    scope_type              VARCHAR(16)     NOT NULL DEFAULT 'ORG',
    org_id                  BIGINT          NULL REFERENCES sys_organization(id),
    contract_id             BIGINT          NOT NULL REFERENCES labor_contract(id),
    task_id                 BIGINT          NOT NULL REFERENCES sign_task(id),
    signer_id               BIGINT          NOT NULL REFERENCES contract_signer(id),
    org_member_id           BIGINT          NULL REFERENCES org_member(id),
    user_id                 BIGINT          NULL REFERENCES sys_user(id),
    seal_id                 BIGINT          NULL REFERENCES org_seal(id),
    version_id              BIGINT          NULL REFERENCES contract_version(id),
    sign_action             VARCHAR(32)     NOT NULL,
    sign_type               VARCHAR(32)     NOT NULL DEFAULT 'AUTO_STAMP',
    signature_image_path    VARCHAR(512),
    stamp_page              INTEGER         NOT NULL DEFAULT 1,
    stamp_x                 DOUBLE PRECISION NOT NULL DEFAULT 360.0,
    stamp_y                 DOUBLE PRECISION NOT NULL DEFAULT 120.0,
    stamp_width             DOUBLE PRECISION,
    stamp_height            DOUBLE PRECISION,
    signed_file_hash        VARCHAR(64),
    sign_comment            VARCHAR(500),
    client_ip               VARCHAR(64),
    user_agent              VARCHAR(255),
    signed_at               TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_sign_record_action CHECK (sign_action IN ('SIGN', 'REJECT')),
    CONSTRAINT chk_sign_record_scope_org CHECK (
        (scope_type = 'ORG' AND org_id IS NOT NULL) OR (scope_type = 'PERSONAL' AND org_id IS NULL)
    )
);

CREATE TABLE IF NOT EXISTS contract_sign_invite (
    id                  BIGSERIAL       PRIMARY KEY,
    contract_id         BIGINT          NOT NULL REFERENCES labor_contract(id),
    invite_token        VARCHAR(64)     NOT NULL UNIQUE,
    initiator_user_id   BIGINT          NOT NULL REFERENCES sys_user(id),
    target_signer_id    BIGINT          NULL REFERENCES contract_signer(id),
    bind_phone          VARCHAR(32),
    expected_name_hint  VARCHAR(64),
    max_uses            INTEGER         NOT NULL DEFAULT 1,
    used_count          INTEGER         NOT NULL DEFAULT 0,
    claimed_by_user_id  BIGINT          NULL REFERENCES sys_user(id),
    claimed_at          TIMESTAMP       NULL,
    expire_at           TIMESTAMP       NOT NULL,
    status              VARCHAR(32)     NOT NULL DEFAULT 'ACTIVE',
    created_at          TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_personal_invite_status CHECK (
        status IN ('ACTIVE', 'CLAIMED', 'REVOKED', 'EXPIRED')
    ),
    CONSTRAINT chk_personal_invite_uses CHECK (max_uses >= 1 AND used_count >= 0)
);

COMMENT ON TABLE contract_sign_invite IS 'One-time QR/link signing invitations for personal C2C contracts without org membership';
CREATE INDEX IF NOT EXISTS idx_personal_invite_contract ON contract_sign_invite(contract_id);
CREATE INDEX IF NOT EXISTS idx_personal_invite_token ON contract_sign_invite(invite_token);

COMMENT ON TABLE sign_record IS 'Immutable audit trail of sealing, signing, and rejection actions';
CREATE INDEX IF NOT EXISTS idx_sign_record_org ON sign_record(org_id);
CREATE INDEX IF NOT EXISTS idx_sign_record_contract ON sign_record(contract_id);
CREATE INDEX IF NOT EXISTS idx_sign_record_task ON sign_record(task_id);

-- -----------------------------------------------------------------------------
-- 3. Blockchain Evidence, Verification & Audit Domain (3 tables)
-- -----------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS blockchain_record (
    id                  BIGSERIAL       PRIMARY KEY,
    org_id              BIGINT          NULL REFERENCES sys_organization(id),
    biz_type            VARCHAR(32)     NOT NULL DEFAULT 'CONTRACT',
    biz_id              BIGINT          NOT NULL,
    biz_code            VARCHAR(128)    NOT NULL,
    contract_id         BIGINT          NULL REFERENCES labor_contract(id),
    version_id          BIGINT          NULL REFERENCES contract_version(id),
    template_version_id BIGINT          NULL REFERENCES contract_template_version(id),
    template_hash       VARCHAR(64),
    prev_evidence_id    VARCHAR(64),
    version_no          INTEGER         NOT NULL DEFAULT 1,
    evidence_id         VARCHAR(64)     NOT NULL UNIQUE,
    file_hash           VARCHAR(64)     NOT NULL,
    chain_mode          VARCHAR(32)     NOT NULL DEFAULT 'LOCAL',
    network_name        VARCHAR(64)     NOT NULL DEFAULT 'FISCO-BCOS-2.x',
    group_id            INTEGER         NOT NULL DEFAULT 1,
    contract_address    VARCHAR(128),
    tx_hash             VARCHAR(128)    NOT NULL,
    block_number        BIGINT          NOT NULL DEFAULT 0,
    block_hash          VARCHAR(128),
    chain_status        VARCHAR(32)     NOT NULL DEFAULT 'CONFIRMED',
    pure_chain_ms       BIGINT          NOT NULL DEFAULT 0,
    total_api_ms        BIGINT          NOT NULL DEFAULT 0,
    raw_receipt         TEXT,
    anchored_by         BIGINT          NULL REFERENCES sys_user(id),
    anchored_at         TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at          TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_blockchain_record_biz_type CHECK (biz_type IN ('TEMPLATE', 'CONTRACT', 'AMENDMENT')),
    CONSTRAINT chk_blockchain_record_chain_mode CHECK (chain_mode IN ('LOCAL', 'FISCO')),
    CONSTRAINT chk_blockchain_record_status CHECK (chain_status IN ('PENDING', 'CONFIRMED', 'FAILED'))
);

COMMENT ON TABLE blockchain_record IS 'Append-only on-chain evidence records for template versions, contracts, and amendments';
CREATE INDEX IF NOT EXISTS idx_blockchain_record_org ON blockchain_record(org_id);
CREATE INDEX IF NOT EXISTS idx_blockchain_record_biz ON blockchain_record(biz_type, biz_id);
CREATE INDEX IF NOT EXISTS idx_blockchain_record_contract ON blockchain_record(contract_id);
CREATE INDEX IF NOT EXISTS idx_blockchain_record_tpl_ver ON blockchain_record(template_version_id);
CREATE INDEX IF NOT EXISTS idx_blockchain_record_hash ON blockchain_record(file_hash);
CREATE INDEX IF NOT EXISTS idx_blockchain_record_tx ON blockchain_record(tx_hash);

CREATE TABLE IF NOT EXISTS verify_record (
    id                      BIGSERIAL       PRIMARY KEY,
    org_id                  BIGINT          NULL REFERENCES sys_organization(id),
    verify_target_type      VARCHAR(32)     NOT NULL DEFAULT 'CONTRACT',
    contract_id             BIGINT          NULL REFERENCES labor_contract(id),
    template_version_id     BIGINT          NULL REFERENCES contract_template_version(id),
    blockchain_record_id    BIGINT          NULL REFERENCES blockchain_record(id),
    verifier_user_id        BIGINT          NULL REFERENCES sys_user(id),
    verify_source           VARCHAR(32)     NOT NULL DEFAULT 'UPLOAD_FILE',
    uploaded_file_name      VARCHAR(255),
    uploaded_file_hash      VARCHAR(64)     NOT NULL,
    expected_file_hash      VARCHAR(64),
    verify_result           VARCHAR(32)     NOT NULL,
    chain_mode              VARCHAR(32)     NOT NULL DEFAULT 'LOCAL',
    pure_verify_ms          BIGINT          NOT NULL DEFAULT 0,
    total_api_ms            BIGINT          NOT NULL DEFAULT 0,
    detail_message          VARCHAR(500),
    client_ip               VARCHAR(64),
    verified_at             TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_verify_target_type CHECK (verify_target_type IN ('CONTRACT', 'TEMPLATE')),
    CONSTRAINT chk_verify_record_chain_mode CHECK (chain_mode IN ('LOCAL', 'FISCO')),
    CONSTRAINT chk_verify_record_result CHECK (
        verify_result IN ('MATCHED', 'TAMPERED', 'NOT_FOUND', 'CHAIN_MISMATCH')
    )
);

COMMENT ON TABLE verify_record IS 'Verification and anti-tampering inspection logs for contracts and templates';
CREATE INDEX IF NOT EXISTS idx_verify_record_org ON verify_record(org_id);
CREATE INDEX IF NOT EXISTS idx_verify_record_contract ON verify_record(contract_id);
CREATE INDEX IF NOT EXISTS idx_verify_record_hash ON verify_record(uploaded_file_hash);

CREATE TABLE IF NOT EXISTS audit_log (
    id              BIGSERIAL       PRIMARY KEY,
    trace_id        VARCHAR(64),
    org_id          BIGINT          NULL REFERENCES sys_organization(id),
    org_member_id   BIGINT          NULL REFERENCES org_member(id),
    user_id         BIGINT          NULL REFERENCES sys_user(id),
    username        VARCHAR(64),
    role_code       VARCHAR(128),
    permission_code VARCHAR(64),
    contract_id     BIGINT          NULL REFERENCES labor_contract(id),
    module_name     VARCHAR(64)     NOT NULL,
    action_name     VARCHAR(128)    NOT NULL,
    request_method  VARCHAR(16),
    request_uri     VARCHAR(255),
    request_params  TEXT,
    response_code   INTEGER,
    success         SMALLINT        NOT NULL DEFAULT 1,
    cost_ms         BIGINT          NOT NULL DEFAULT 0,
    client_ip       VARCHAR(64),
    user_agent      VARCHAR(255),
    error_message   VARCHAR(500),
    created_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE audit_log IS 'Tenant-isolated operation and security audit log';
CREATE INDEX IF NOT EXISTS idx_audit_log_org_created ON audit_log(org_id, created_at);
CREATE INDEX IF NOT EXISTS idx_audit_log_user ON audit_log(user_id);
CREATE INDEX IF NOT EXISTS idx_audit_log_contract ON audit_log(contract_id);

-- -----------------------------------------------------------------------------
-- 4. System Support Domain (1 table)
-- -----------------------------------------------------------------------------

CREATE TABLE IF NOT EXISTS notification (
    id              BIGSERIAL       PRIMARY KEY,
    event_id        VARCHAR(64)     NULL,
    org_id          BIGINT          NULL REFERENCES sys_organization(id),
    org_name        VARCHAR(128)    NULL,
    user_id         BIGINT          NOT NULL REFERENCES sys_user(id),
    biz_type        VARCHAR(32)     NOT NULL,
    biz_id          BIGINT          NULL,
    target_path     VARCHAR(255)    NULL,
    title           VARCHAR(128)    NOT NULL,
    content         VARCHAR(1000)   NOT NULL,
    read_status     SMALLINT        NOT NULL DEFAULT 0,
    read_at         TIMESTAMP,
    created_at      TIMESTAMP       NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE notification IS 'Organization-tagged in-app notification inbox';
CREATE UNIQUE INDEX IF NOT EXISTS uk_notification_event_id ON notification(event_id) WHERE event_id IS NOT NULL;
CREATE INDEX IF NOT EXISTS idx_notification_user_read ON notification(user_id, read_status);
CREATE INDEX IF NOT EXISTS idx_notification_org_user ON notification(org_id, user_id, read_status);
CREATE INDEX IF NOT EXISTS idx_notification_biz ON notification(biz_type, biz_id);
