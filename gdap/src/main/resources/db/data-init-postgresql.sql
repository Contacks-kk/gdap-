-- =============================================================================
-- GDAP - Initial Seed Data for Multi-Tenant SaaS PostgreSQL Schema (23 tables)
-- Demo accounts default password: Gdap@2026 (BCrypt hashed, rotate in production)
-- =============================================================================

-- 1. System Fine-Grained Permission Dictionary (15 permissions)
INSERT INTO sys_permission (id, perm_code, perm_name, module_name, description) VALUES
    (1,  'org:manage',          '组织设置管理',     'ORG',      '编辑组织资料、停用或转移组织'),
    (2,  'org:member:manage',   '成员与部门管理',   'ORG',      '部门树维护、邀请成员、离职/启用状态管理'),
    (3,  'org:role:assign',     '角色与权限分配',   'ORG',      '自定义组织角色并分配权限与成员角色'),
    (4,  'org:seal:manage',     '企业印章管理',     'SEAL',     '上传/启停企业公章、指定印章保管人'),
    (5,  'org:invite:create',   '邀请链接/二维码',  'INVITE',   '生成与撤销加入组织或入会签约邀请'),
    (6,  'template:view',       '查看合同模板',     'TEMPLATE', '查看已发布模板及历史修订记录'),
    (7,  'template:draft',      '起草模板草稿',     'TEMPLATE', '创建与编辑合同模板草稿'),
    (8,  'template:publish',    '发布模板上链',     'TEMPLATE', '审核发布模板版本并上链存证'),
    (9,  'contract:view_all',   '查看全部合同',     'CONTRACT', '查看本组织内全部合同与存证详情'),
    (10, 'contract:launch',     '发起/批量发签',    'CONTRACT', '基于已发布模板单发或批量发起劳动合同'),
    (11, 'contract:amend',      '发起合同修改',     'CONTRACT', '对已签约上链合同发起变更/补充提案'),
    (12, 'contract:revoke',     '撤销未签合同',     'CONTRACT', '撤销草稿或尚未终版固化的合同'),
    (13, 'seal:company_stamp',  '企业用印盖章',     'SEAL',     '审核并对待签合同/修改草案加盖企业印章'),
    (14, 'evidence:view',       '查看存证台账',     'EVIDENCE', '查看本组织链上存证回执与耗时指标'),
    (15, 'audit:view',          '查看审计日志',     'AUDIT',    '查看本组织全链路安全操作审计日志'),
    (16, 'dashboard:view',      '查看组织看板',     'DASHBOARD','查看本组织 KPI 概览与耗时趋势')
ON CONFLICT (id) DO NOTHING;

-- 2. Platform Preset Roles (org_id IS NULL)
INSERT INTO sys_role (id, org_id, role_code, role_name, description, is_system, status) VALUES
    (101, NULL, 'ORG_OWNER',      '组织所有者/老板', '企业最高负责人，拥有全部组织与用印授权权限', 1, 1),
    (102, NULL, 'ORG_ADMIN',      '组织系统管理员',  '维护组织架构、成员与角色，默认不含用印权限', 1, 1),
    (103, NULL, 'LEGAL_COUNSEL',  '法务合规官',      '起草、审核与发布合同模板上链，管理合同修订', 1, 1),
    (104, NULL, 'HR_OPERATOR',    'HR 经办人',       '基于模板单发/批量发签、邀请入职、发起修改', 1, 1),
    (105, NULL, 'SEAL_CUSTODIAN', '印章管理员',      '管理企业电子印章与用印审批盖章',             1, 1),
    (106, NULL, 'EMPLOYEE',       '普通员工',        '签署合同、确认修改提案、查看本人合同与历史', 1, 1),
    (107, NULL, 'AUDITOR',        '合规审计员',      '只读查看审计日志、存证台账与模板修订记录',   1, 1)
ON CONFLICT (id) DO NOTHING;

-- 3. Preset Role -> Permission Mappings
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT 101, id FROM sys_permission
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT 102, id FROM sys_permission WHERE perm_code IN (
    'org:manage', 'org:member:manage', 'org:role:assign', 'org:invite:create',
    'template:view', 'evidence:view', 'audit:view', 'dashboard:view'
)
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT 103, id FROM sys_permission WHERE perm_code IN (
    'template:view', 'template:draft', 'template:publish',
    'contract:view_all', 'contract:amend', 'evidence:view', 'dashboard:view'
)
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT 104, id FROM sys_permission WHERE perm_code IN (
    'org:member:manage', 'org:invite:create', 'template:view', 'template:draft',
    'contract:view_all', 'contract:launch', 'contract:amend', 'contract:revoke',
    'evidence:view', 'dashboard:view'
)
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT 105, id FROM sys_permission WHERE perm_code IN (
    'org:seal:manage', 'seal:company_stamp', 'contract:view_all',
    'template:view', 'evidence:view', 'dashboard:view'
)
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT 106, id FROM sys_permission WHERE perm_code IN (
    'template:view'
)
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT 107, id FROM sys_permission WHERE perm_code IN (
    'template:view', 'contract:view_all', 'evidence:view', 'audit:view', 'dashboard:view'
)
ON CONFLICT (role_id, permission_id) DO NOTHING;

-- 4. Demo Global Users (Password: Gdap@2026)
INSERT INTO sys_user (
    id, username, password_hash, real_name, phone, email,
    default_org_id, last_active_org_id, is_verifier_enabled, status
) VALUES
    (
        3001, 'boss_lin',
        '$2a$10$gGIPj/CC073a8q2IIgjnUewC1b2uWRKevY.exaAkvJF/31tSbGQym',
        '林致远', '13800001000', 'boss_lin@gdap-demo.example',
        NULL, NULL, 1, 1
    ),
    (
        3002, 'hr_admin',
        '$2a$10$gGIPj/CC073a8q2IIgjnUewC1b2uWRKevY.exaAkvJF/31tSbGQym',
        '陈思源', '13800001001', 'hr_admin@xingchen-demo.example',
        NULL, NULL, 1, 1
    ),
    (
        3003, 'emp_zhang',
        '$2a$10$y1ZaQ75cq2m8jhFMj1vKz..lPVw9j8JYPq4SFbiPjL9zVJZfDbNEC',
        '张子墨', '13800001002', 'emp_zhang@xingchen-demo.example',
        NULL, NULL, 1, 1
    ),
    (
        3004, 'verifier_auditor',
        '$2a$10$tnnun5oTbGAkPwZ8TnTw8uvjQWut54lB0gCorjz9Z.0ihlf7VSTnG',
        '陆鉴真', '13800001003', 'verifier@audit-demo.example',
        NULL, NULL, 1, 1
    )
ON CONFLICT (id) DO NOTHING;

-- 5. Demo Organizations (Two active orgs + one historical org demo via LEFT membership)
INSERT INTO sys_organization (
    id, org_name, unified_social_credit_code, legal_representative, owner_user_id,
    contact_phone, contact_email, address, status
) VALUES
    (
        1001, '星辰数科有限公司', '91310000MA1FL8888X', '林致远', 3001,
        '021-68889900', 'hr@xingchen-demo.example', '上海市浦东新区张江高科技园区示范路88号', 1
    ),
    (
        1002, '云帆区块链研习社', '91330100MA2KL9999Y', '林致远', 3001,
        '0571-88886600', 'contact@yunfan-demo.example', '浙江省杭州市余杭区梦想小镇66号', 1
    ),
    (
        1003, '启明软件（历史演示）', '91320100MA1OLD777Z', '林致远', 3001,
        '025-66665500', 'archive@qiming-demo.example', '江苏省南京市雨花台区软件大道12号', 1
    )
ON CONFLICT (id) DO NOTHING;

UPDATE sys_user SET default_org_id = 1001, last_active_org_id = 1001 WHERE id = 3002 AND default_org_id IS NULL;
UPDATE sys_user SET default_org_id = 1001, last_active_org_id = 1001 WHERE id = 3003 AND default_org_id IS NULL;

-- 6. Demo Departments
INSERT INTO sys_department (
    id, org_id, parent_id, dept_name, dept_code, leader_name, sort_order, status
) VALUES
    (2001, 1001, NULL, '人力资源中心', 'HR_CENTER', '陈思源', 1, 1),
    (2002, 1001, NULL, '研发工程部',   'RD_DEPT',   '周明远', 2, 1),
    (2003, 1001, 2002, '区块链平台组', 'RD_CHAIN',  '张子墨', 3, 1),
    (2004, 1002, NULL, '社区运营组',   'OPS_GRP',   '林致远', 1, 1)
ON CONFLICT (id) DO NOTHING;

-- 7. Demo Organization Memberships (boss_lin owns org 1001 & 1002; emp_zhang active in 1001 & 1002, LEFT in 1003)
INSERT INTO org_member (
    id, org_id, user_id, dept_id, employee_no, member_status, joined_at, left_at
) VALUES
    (5001, 1001, 3001, NULL, 'BOSS-0001', 'ACTIVE', CURRENT_TIMESTAMP - INTERVAL '365 days', NULL),
    (5002, 1002, 3001, 2004, 'BOSS-0002', 'ACTIVE', CURRENT_TIMESTAMP - INTERVAL '200 days', NULL),
    (5003, 1001, 3002, 2001, 'HR-0001',   'ACTIVE', CURRENT_TIMESTAMP - INTERVAL '300 days', NULL),
    (5004, 1001, 3003, 2003, 'EMP-0002',  'ACTIVE', CURRENT_TIMESTAMP - INTERVAL '180 days', NULL),
    (5005, 1002, 3003, 2004, 'MEM-0018',  'ACTIVE', CURRENT_TIMESTAMP - INTERVAL '60 days',  NULL),
    (5006, 1003, 3003, NULL, 'OLD-0009',  'LEFT',   CURRENT_TIMESTAMP - INTERVAL '700 days', CURRENT_TIMESTAMP - INTERVAL '200 days')
ON CONFLICT (id) DO NOTHING;

-- 8. Demo Member Role Assignments
INSERT INTO org_member_role (org_id, member_id, role_id, assigned_by_member_id) VALUES
    (1001, 5001, 101, 5001), -- boss_lin: ORG_OWNER in 1001
    (1002, 5002, 101, 5002), -- boss_lin: ORG_OWNER in 1002
    (1001, 5003, 104, 5001), -- hr_admin: HR_OPERATOR in 1001
    (1001, 5003, 103, 5001), -- hr_admin: LEGAL_COUNSEL in 1001 (demo template publish)
    (1001, 5004, 106, 5003), -- emp_zhang: EMPLOYEE in 1001
    (1002, 5005, 106, 5002), -- emp_zhang: EMPLOYEE in 1002
    (1003, 5006, 106, NULL)  -- emp_zhang: historical EMPLOYEE in 1003
ON CONFLICT (member_id, role_id) DO NOTHING;

-- 9. Demo Template Header + Draft Version 1 (can be published & anchored from UI/API)
INSERT INTO contract_template (
    id, org_id, template_code, template_name, category, latest_version_no, status, created_by_member_id
) VALUES (
    4001, 1001, 'TPL-LABOR-STD', '标准固定期限劳动合同模板', 'LABOR_CONTRACT', 1, 1, 5003
) ON CONFLICT (id) DO NOTHING;

INSERT INTO contract_template_version (
    id, template_id, org_id, version_no, content_html, variables_schema,
    change_summary, publish_status, chain_status
) VALUES (
    4101, 4001, 1001, 1,
    '<h1>劳动合同书</h1><p>甲方（用人单位）：{{companyName}}</p><p>乙方（劳动者）：{{employeeName}}</p><p>合同期限：{{effectiveDate}} 至 {{expireDate}}</p><p>工作岗位：{{position}}</p><p>双方同意采用电子签章签署并经 FISCO BCOS 区块链进行可信存证。</p>',
    '{"fields":["companyName","employeeName","effectiveDate","expireDate","position"]}',
    '初始标准劳动合同版本', 'DRAFT', 'NONE'
) ON CONFLICT (id) DO NOTHING;

-- 10. Sync PostgreSQL BIGSERIAL sequences past seeded IDs
SELECT setval(pg_get_serial_sequence('sys_permission', 'id'),             GREATEST((SELECT COALESCE(MAX(id), 1) FROM sys_permission), 16));
SELECT setval(pg_get_serial_sequence('sys_role', 'id'),                   GREATEST((SELECT COALESCE(MAX(id), 1) FROM sys_role), 107));
SELECT setval(pg_get_serial_sequence('sys_organization', 'id'),           GREATEST((SELECT COALESCE(MAX(id), 1) FROM sys_organization), 1003));
SELECT setval(pg_get_serial_sequence('sys_department', 'id'),             GREATEST((SELECT COALESCE(MAX(id), 1) FROM sys_department), 2004));
SELECT setval(pg_get_serial_sequence('sys_user', 'id'),                   GREATEST((SELECT COALESCE(MAX(id), 1) FROM sys_user), 3004));
SELECT setval(pg_get_serial_sequence('contract_template', 'id'),          GREATEST((SELECT COALESCE(MAX(id), 1) FROM contract_template), 4001));
SELECT setval(pg_get_serial_sequence('contract_template_version', 'id'),  GREATEST((SELECT COALESCE(MAX(id), 1) FROM contract_template_version), 4101));
SELECT setval(pg_get_serial_sequence('org_member', 'id'),                 GREATEST((SELECT COALESCE(MAX(id), 1) FROM org_member), 5006));
