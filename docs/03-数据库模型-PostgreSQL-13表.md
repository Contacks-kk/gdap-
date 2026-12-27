# 03 - 数据库模型（PostgreSQL 13 表）

> **来源基线**：严格对齐任务书/图 4-3 要求的 13 张表逻辑模型，以及当前工作区已落地的 [`gdap/src/main/resources/db/schema-postgresql.sql`](file:///D:/Project/zbb/GraduationProject/gdap/src/main/resources/db/schema-postgresql.sql)（PostgreSQL 15+）。  
> **安全说明**：本文档不包含任何真实数据库密码、IP 凭据或带明文密码的连接串。

---

## 1. 四大域总览（共 13 张表）

> [!NOTE]
> `schema-postgresql.sql` 将 **`audit_log`** 归在“区块链存证域”（3 表），`notification` 单独归为“系统支撑域”（1 表），合计 **3 + 6 + 3 + 1 = 13 张表**。若论文第 4 章中将 `audit_log` 与 `notification` 合称为“系统支撑/审计通知域”（3 + 6 + 2 + 2 = 13 表），表名与结构完全一致，只需保持文字口径统一即可。

| 业务域 | 序号 | 表名 | 中文职责 | 核心业务键 / 唯一约束 | 软删除 |
| :--- | :---: | :--- | :--- | :--- | :---: |
| **一、用户组织域（3 表）** | 1 | `sys_company` | 企业租户表 | `unified_social_credit_code` UNIQUE | ✅ `deleted` |
| | 2 | `sys_department` | 企业部门层级表（自关联 `parent_id`） | `(company_id, dept_code)` UNIQUE | ✅ `deleted` |
| | 3 | `sys_user` | 平台用户账号表（三角色） | `username` UNIQUE | ✅ `deleted` |
| **二、合同业务域（6 表）** | 4 | `contract_template` | 标准劳动合同模板表 | `template_code` UNIQUE | ✅ `deleted` |
| | 5 | `labor_contract` | 劳动合同主实体表 | `contract_no` UNIQUE | ✅ `deleted` |
| | 6 | `contract_signer` | 有序合同签署人表 | `(contract_id, sign_order)` UNIQUE | ❌ 历史留痕 |
| | 7 | `contract_version` | 合同不可变 PDF 版本快照表 | `(contract_id, version_no)` UNIQUE | ❌ 不可删 |
| | 8 | `sign_task` | 按 `sign_order` 调度的签署任务表 | `task_no` UNIQUE | ❌ 状态机流转 |
| | 9 | `sign_record` | 单次签署/拒签操作与签章坐标审计表 | `id` PK | ❌ 不可删 |
| **三、区块链存证域（3 表）** | 10 | `blockchain_record` | 终版合同链上存证回执表 | `evidence_id` UNIQUE；`(contract_id, version_id)` UNIQUE | ❌ 不可删 |
| | 11 | `verify_record` | 文件/哈希验真与防篡改日志表 | `id` PK | ❌ 不可删 |
| | 12 | `audit_log` | 全链路操作与安全审计日志表 | `id` PK | ❌ 不可删 |
| **四、系统支撑域（1 表）** | 13 | `notification` | 站内通知收件箱表 | `id` PK | ❌ `read_status` |

---

## 2. 核心实体关系图（ER Diagram）

```mermaid
erDiagram
    sys_company ||--o{ sys_department : "has"
    sys_department ||--o{ sys_department : "parent_id"
    sys_company ||--o{ sys_user : "employs (nullable for VERIFIER)"
    sys_department ||--o{ sys_user : "contains (nullable)"
    sys_company ||--o{ contract_template : "owns (nullable for public)"
    sys_user ||--o{ contract_template : "created_by"

    sys_company ||--o{ labor_contract : "owns"
    contract_template ||--o{ labor_contract : "derived_from (nullable)"
    sys_user ||--o{ labor_contract : "initiator_id"

    labor_contract ||--o{ contract_signer : "has_ordered"
    sys_user ||--o{ contract_signer : "binds (nullable)"
    labor_contract ||--o{ contract_version : "snapshots"
    sys_user ||--o{ contract_version : "created_by"

    labor_contract ||--o{ sign_task : "schedules"
    contract_signer ||--o{ sign_task : "assigned_to"
    sys_user ||--o{ sign_task : "assignee_user_id"

    labor_contract ||--o{ sign_record : "records"
    sign_task ||--o{ sign_record : "executes"
    contract_signer ||--o{ sign_record : "signed_by"
    contract_version ||--o{ sign_record : "produces"

    labor_contract ||--o{ blockchain_record : "anchored"
    contract_version ||--o{ blockchain_record : "anchors_version"
    labor_contract ||--o{ verify_record : "verified (nullable)"
    blockchain_record ||--o{ verify_record : "matched_against (nullable)"
    sys_user ||--o{ verify_record : "verifier_user_id"

    sys_user ||--o{ audit_log : "actor"
    labor_contract ||--o{ audit_log : "target"
    sys_user ||--o{ notification : "receives"
```

---

## 3. MySQL → PostgreSQL 关键类型映射表

| 逻辑含义 | 原 MySQL 8.0.20 写法 | 新 PostgreSQL 15+ 写法 | 迁移注意事项 |
| :--- | :--- | :--- | :--- |
| 自增主键 | `BIGINT AUTO_INCREMENT` | **`BIGSERIAL PRIMARY KEY`** | 对应 MyBatis-Plus `id-type: auto`；若使用逻辑迁移导入历史 ID，需同步 `setval()` 重置序列。 |
| 短状态/布尔标记 | `TINYINT` | **`SMALLINT`** | PGSQL 无 `TINYINT` 类型；`status`/`deleted`/`is_final`/`read_status`/`success` 统一用 `SMALLINT`。 |
| 浮点坐标 | `DOUBLE` | **`DOUBLE PRECISION`** | `sign_record.stamp_x` / `stamp_y`；用于确定性盖章定位。 |
| 长文本/JSON | `LONGTEXT` / `TEXT` | **`TEXT`** | `content_html`、`variables_schema`、`raw_receipt`、`request_params`。 |
| 时间戳 | `DATETIME` | **`TIMESTAMP`** | Jackson 全局配置 `Asia/Shanghai` 与 `yyyy-MM-dd HH:mm:ss`；若未来跨时区部署，可升级为 `TIMESTAMPTZ`。 |
| 枚举值约束 | 注释约定 / `ENUM` | **`VARCHAR(32)` + `CHECK (...)`** | PGSQL 中用 `CHECK` 约束替代刚性 `ENUM`，后续扩展枚举更易 `ALTER`。 |
| 字段/表注释 | `COMMENT '...'` 内联 | **`COMMENT ON TABLE / COLUMN ...`** | PGSQL 不支持在 `CREATE TABLE` 列定义末尾直接写 `COMMENT`。 |
| 建表与索引幂等 | `CREATE TABLE IF NOT EXISTS` | `CREATE TABLE/INDEX IF NOT EXISTS` | 支持重复执行初始化脚本（约束重复需注意）。 |

---

## 4. 关键外键可空性修正说明（防反例设计）

旧版图 4-2/图 4-3 概念设计中部分外键默认为 `NOT NULL`，直接建表会导致实际业务无法写入。当前 `schema-postgresql.sql` 已修正以下 **7 处关键可空外键**：

| 表.字段 | 可空性 | 为何必须允许 `NULL` |
| :--- | :---: | :--- |
| `sys_department.parent_id` | `NULL` | 顶级根部门没有父部门。 |
| `sys_user.company_id`、`dept_id` | `NULL` | 独立第三方验真用户（`VERIFIER`）不属于任何企业或部门。 |
| `contract_template.company_id` | `NULL` | 支持平台内置公共劳动合同模板（跨企业复用）。 |
| `labor_contract.template_id` | `NULL` | 允许 HR 直接上传自定义 PDF 或空白起草，不强制依赖模板。 |
| `labor_contract.final_version_id` | `NULL` | 合同在 `DRAFT` / `PENDING_SIGN` / `PARTIALLY_SIGNED` / `REJECTED` 阶段尚无终版；**同时刻意省略外键定义以规避与 `contract_version` 的循环建表依赖**（见第 6 节缺口说明）。 |
| `contract_signer.user_id`、`sign_task.assignee_user_id` | `NULL` | 兼容预录入外部签署人（尚未注册系统账号但有姓名/手机号）。 |
| `verify_record.contract_id`、`blockchain_record_id` | `NULL` | 当第三方上传**伪造/未知文件**（`NOT_FOUND`）时，库中不存在对应合同或存证记录，但仍必须落库记录本次验真审计行为！ |

---

## 5. 各域核心字段与 `CHECK` / 索引清单

### 5.1 用户组织域（3 表）

| 表名 | 核心字段摘要 | 约束与索引 |
| :--- | :--- | :--- |
| `sys_company` | `id`, `company_name`, `unified_social_credit_code`, `legal_representative`, `contact_phone`, `contact_email`, `address`, `seal_image_path`, `status(1=ACTIVE,0=DISABLED)` | PK `id`；UK `unified_social_credit_code` |
| `sys_department` | `id`, `company_id(NN)`, `parent_id`, `dept_name`, `dept_code`, `leader_name`, `sort_order`, `status` | UK `(company_id, dept_code)`；IDX `company_id`, `parent_id` |
| `sys_user` | `id`, `company_id`, `dept_id`, `username`, `password_hash`, `real_name`, `role_code`, `employee_no`, `phone`, `email`, `id_card_hash`, `signature_image_path`, `status`, `last_login_at` | UK `username`；CHK `role_code IN ('ADMIN_HR','EMPLOYEE','VERIFIER')`；IDX `company_id`, `dept_id`, `role_code` |

### 5.2 合同业务域（6 表）

| 表名 | 核心字段摘要 | 约束与索引 |
| :--- | :--- | :--- |
| `contract_template` | `id`, `company_id`, `template_code`, `template_name`, `category('LABOR_CONTRACT')`, `version_no`, `content_html`, `variables_schema`, `file_path`, `status`, `created_by` | UK `template_code`；IDX `company_id` |
| `labor_contract` | `id`, `contract_no`, `title`, `company_id(NN)`, `template_id`, `initiator_id(NN)`, `contract_type('FIXED_TERM')`, `status`, `current_version_no`, `final_version_id`, `chain_status`, `final_file_hash`, `effective_date`, `expire_date`, `remark` | UK `contract_no`；CHK `status` (8 态)；CHK `chain_status` (4 态)；IDX `company_id`, `initiator_id`, `status`, `final_file_hash` |
| `contract_signer` | `id`, `contract_id(NN)`, `user_id`, `signer_role`, `signer_name`, `signer_phone`, `sign_order`, `sign_status`, `sign_deadline`, `signed_at` | UK `(contract_id, sign_order)`；CHK `sign_status IN ('PENDING','SIGNED','REJECTED')`；IDX `contract_id`, `user_id` |
| `contract_version` | `id`, `contract_id(NN)`, `version_no`, `version_stage`, `file_name`, `file_path`, `file_size`, `file_hash`, `is_final`, `chain_status`, `created_by`, `created_at` | UK `(contract_id, version_no)`；CHK `version_stage` (3 态)；CHK `chain_status` (4 态)；IDX `contract_id`, `file_hash` |
| `sign_task` | `id`, `task_no`, `contract_id(NN)`, `signer_id(NN)`, `assignee_user_id`, `sign_order`, `task_status`, `due_at`, `completed_at` | UK `task_no`；CHK `task_status` (6 态)；IDX `contract_id`, `assignee_user_id`, `task_status` |
| `sign_record` | `id`, `contract_id(NN)`, `task_id(NN)`, `signer_id(NN)`, `user_id`, `version_id`, `sign_action`, `sign_type('AUTO_STAMP')`, `signature_image_path`, `stamp_page`, `stamp_x`, `stamp_y`, `signed_file_hash`, `sign_comment`, `client_ip`, `user_agent`, `signed_at` | CHK `sign_action IN ('SIGN','REJECT')`；IDX `contract_id`, `task_id` |

### 5.3 区块链存证域（3 表）

| 表名 | 核心字段摘要 | 约束与索引 |
| :--- | :--- | :--- |
| `blockchain_record` | `id`, `contract_id(NN)`, `version_id(NN)`, `evidence_id`, `file_hash`, **`chain_mode('LOCAL')`**, `network_name('FISCO-BCOS-2.x')`, `group_id(1)`, `contract_address`, `tx_hash`, `block_number`, `block_hash`, `chain_status`, **`pure_chain_ms`**, **`total_api_ms`**, `raw_receipt`, `anchored_by`, `anchored_at`, `created_at` | UK `evidence_id`；UK `(contract_id, version_id)`；CHK `chain_status IN ('PENDING','CONFIRMED','FAILED')`；IDX `contract_id`, `file_hash`, `tx_hash` |
| `verify_record` | `id`, `contract_id`, `blockchain_record_id`, `verifier_user_id`, `verify_source('UPLOAD_FILE')`, `uploaded_file_name`, `uploaded_file_hash`, `expected_file_hash`, `verify_result`, **`chain_mode('LOCAL')`**, **`pure_verify_ms`**, **`total_api_ms`**, `detail_message`, `client_ip`, `verified_at` | CHK `verify_result IN ('MATCHED','TAMPERED','NOT_FOUND','CHAIN_MISMATCH')`；IDX `contract_id`, `uploaded_file_hash` |
| `audit_log` | `id`, `trace_id`, `user_id`, `username`, `role_code`, `company_id`, `contract_id`, `module_name`, `action_name`, `request_method`, `request_uri`, `request_params`, `response_code`, `success`, `cost_ms`, `client_ip`, `user_agent`, `error_message`, `created_at` | IDX `user_id`, `contract_id`, `created_at` |

### 5.4 系统支撑域（1 表）

| 表名 | 核心字段摘要 | 约束与索引 |
| :--- | :--- | :--- |
| `notification` | `id`, `user_id(NN)`, `company_id`, `biz_type`, `biz_id`, `title`, `content`, `read_status(0/1)`, `read_at`, `created_at` | IDX `(user_id, read_status)`, `(biz_type, biz_id)` |

---

## 6. 当前 DDL 约束缺口与加固建议 `[风险/缺口]`

核查 `schema-postgresql.sql` 后，建议在后续版本迁移脚本中补齐以下 4 项数据库级护栏（不改变 13 表结构）：

| 编号 | 风险/缺口 | 影响 | 推荐 PGSQL 加固 SQL（示例） |
| :--- | :--- | :--- | :--- |
| **DB-G1** | `contract_version` 缺少“每合同仅允许一个终版”的部分唯一索引 | 并发bug或误操作可能插入两条 `is_final = 1` 的记录，破坏 **INV-01** | `CREATE UNIQUE INDEX uk_contract_version_single_final ON contract_version(contract_id) WHERE is_final = 1;` |
| **DB-G2** | `labor_contract.final_version_id` 无显式外键约束 | 理论上有悬空 `final_version_id` 风险（目前为规避循环建表依赖有意留空） | 在所有 `CREATE TABLE` 完成后追加 `ALTER TABLE labor_contract ADD CONSTRAINT fk_labor_contract_final_version FOREIGN KEY (final_version_id) REFERENCES contract_version(id);` |
| **DB-G3** | `blockchain_record.chain_mode` 与 `verify_record.chain_mode` 无枚举 `CHECK` 约束 | 误写 `'local'`/`'LOCAL'`/`'mock'` 等不一致值导致统计口径断裂 | `CHECK (chain_mode IN ('LOCAL', 'FISCO'))` |
| **DB-G4** | `audit_log.request_params` 潜在敏感信息落库风险 | 登录/修改密码接口若直接序列化请求体，可能将明文密码或身份证写入审计表 | AOP 审计切面强制脱敏（屏蔽 `password`/`token`/`secret`/`idCard` 字段）；`id_card_hash` 仅存哈希。 |
| **DB-G5** | `labor_contract.chain_status` 与 `contract_version.chain_status` 双字段冗余 | 若业务代码只更新其一，会出现状态分裂 | 上链回执落库必须在同一本地 `@Transactional` 事务中同步更新 `blockchain_record`、`labor_contract`（含 `status='ON_CHAIN'`）与终版 `contract_version`。 |
