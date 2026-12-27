# 05 - 后端 API 与前端页面映射

> **状态说明**：本文件定义的 REST API、错误码、Redis 键空间与三角色路由为 **`[规划契约]`**，用于指导 `gdap` Java 模块与 `frontend`（基于已初始化的 `v3-admin-vite` `5.2.0`）并行开发与联调验收。

---

## 1. 统一响应体与错误处理规范

### 1.1 统一响应结构（`Result<T>`）

```json
{
  "code": 0,
  "message": "ok",
  "data": {},
  "traceId": "c1f8a2e0b4d14a9ea1",
  "timestamp": "2026-12-20 21:00:00"
}
```

> [!TIP]
> 约定 `code === 0` 为成功，与 `v3-admin-vite` 默认 Axios 拦截器习惯（可无缝对接或 1 行修改 `request.ts`）保持一致；涉及存证/验真接口的 `data` 中**必须**包含 `chainMode`（`"LOCAL"` | `"FISCO"`）与 `networkName`。

### 1.2 错误码分段表

| 错误码段 | 典型错误码 | HTTP 状态 | 说明与前端动作 |
| :--- | :--- | :---: | :--- |
| `0` | `OK` | 200 | 请求成功 |
| `1000-1099` | `PARAM_INVALID(1001)`、`FILE_TYPE_INVALID(1002)`、`FILE_SIZE_EXCEEDED(1003)` | 400 | 参数/上传校验失败（仅允许 `.pdf`，最大 20MB） |
| `1100-1199` | `UNAUTHORIZED(1101)`、`TOKEN_EXPIRED(1102)`、`TOKEN_REVOKED(1103)` | 401 | 未登录或 Token 已在 Redis 黑名单中，跳回 `/login` |
| `1200-1299` | `FORBIDDEN(1201)`、`CROSS_COMPANY_DENIED(1202)`、`NOT_CURRENT_SIGNER(1203)` | 403 | 越权访问或未轮到当前 `sign_order` |
| `1300-1399` | `NOT_FOUND(1301)`、`CONTRACT_FINALIZED(1302)`、`TASK_ALREADY_COMPLETED(1303)`、`INVALID_STATE_TRANSITION(1304)` | 404/409 | 资源不存在、终版不可修改（**INV-01**）或状态机非法跳转 |
| `1400-1499` | `CHAIN_ANCHOR_FAILED(1401)`、`CHAIN_DUPLICATE(1402)`、`CHAIN_UNAVAILABLE(1403)`、`HASH_FORMAT_INVALID(1404)` | 502/409 | 链上存证失败/防覆盖拦截/节点不可用/非 64 位小写 hex |
| `1500-1599` | `RATE_LIMITED(1501)`、`VERIFY_DUPLICATE_LOCK(1502)` | 429 | 触发 Redis 限流或验真幂等锁，提示稍后重试 |
| `5000` | `INTERNAL_ERROR(5000)` | 500 | 服务端未捕获异常（仅返回 `traceId`，不泄露堆栈或凭据） |

---

## 2. 核心 REST API 契约（按模块）

所有业务接口统一前缀 **`/api/v1`**，除 `/auth/login`、`/auth/register-verifier`、`/health` 外均需携带 `Authorization: Bearer <token>`。

| 模块 | HTTP 方法与路径 | 允许角色 | 核心请求/响应说明 | 关联数据表 |
| :--- | :--- | :--- | :--- | :--- |
| **认证与用户** | `POST /api/v1/auth/login` | 匿名 | 账号密码登录 → JWT + 用户信息 + `roleCode` | `sys_user`, Redis |
| | `POST /api/v1/auth/logout` | 全角色 | 将当前 JWT `jti` 写入 Redis 黑名单（TTL=剩余有效期） | Redis, `audit_log` |
| | `POST /api/v1/auth/register-verifier` | 匿名 | 注册独立第三方验真账号（`company_id=NULL`） | `sys_user` |
| | `GET /api/v1/auth/me` | 全角色 | 获取当前用户信息、角色与企业/部门摘要 | `sys_user` |
| **组织与用户管理** | `GET/POST/PUT /api/v1/org/company` | `ADMIN_HR` | 查询/维护本企业信息与公章路径 | `sys_company` |
| | `GET/POST/PUT/DELETE /api/v1/org/departments` | `ADMIN_HR` | 部门树 CRUD（软删除） | `sys_department` |
| | `GET/POST/PUT /api/v1/org/users` | `ADMIN_HR` | 本企业员工账号管理、重置密码、启用/禁用 | `sys_user` |
| **合同模板** | `GET /api/v1/templates` | `ADMIN_HR` | 分页查询（含本企业模板 + 公共模板） | `contract_template` |
| | `POST/PUT/DELETE /api/v1/templates/{id?}` | `ADMIN_HR` | 模板新增、HTML 内容与变量 Schema 维护、版本递增 | `contract_template` |
| **合同生命周期** | `GET /api/v1/contracts` | `ADMIN_HR`, `EMPLOYEE` | 列表查询（`EMPLOYEE` 仅返回本人参与签署合同） | `labor_contract` |
| | `POST /api/v1/contracts` | `ADMIN_HR` | 起草合同、生成初始 `DRAFT` PDF 并落盘算哈希 | `labor_contract`, `contract_version`, `contract_signer` |
| | `GET /api/v1/contracts/{id}` | `ADMIN_HR`, `EMPLOYEE`(参与) | 详情、签署进度、版本列表、链上存证摘要 | 多表聚合 |
| | `POST /api/v1/contracts/{id}/launch` | `ADMIN_HR` | 锁定签署顺序并发起签署，激活第 1 顺位 `sign_task` | `labor_contract`, `sign_task`, `notification` |
| | `POST /api/v1/contracts/{id}/revoke` | `ADMIN_HR` | 撤销 `DRAFT`/`PENDING_SIGN` 合同，取消未完成任务 | `labor_contract`, `sign_task` |
| | `GET /api/v1/contracts/{id}/versions/{vid}/download` | `ADMIN_HR`, `EMPLOYEE`(参与) | 直接流式下载已落盘 PDF 原文件（**严禁重渲染**） | `contract_version` |
| **签署任务与记录** | `GET /api/v1/sign-tasks/my` | `EMPLOYEE`, `ADMIN_HR` | 我的待办/已办签署任务 | `sign_task` |
| | `POST /api/v1/sign-tasks/{taskId}/sign` | 当前顺位签署人 | 执行确定性 PDF 签章、先落盘后算哈希、推进下一顺位或固化终版 | `sign_task`, `sign_record`, `contract_version`, `labor_contract` |
| | `POST /api/v1/sign-tasks/{taskId}/reject` | 当前顺位签署人 | 拒签并填写 `sign_comment`，终止后续任务并通知 HR | `sign_task`, `sign_record`, `labor_contract`, `notification` |
| | `GET /api/v1/contracts/{id}/sign-records` | `ADMIN_HR`, `EMPLOYEE`(参与) | 查询签署轨迹与签章坐标 | `sign_record` |
| **链上存证** | `POST /api/v1/evidence/contracts/{contractId}/anchor` | `ADMIN_HR` | 校验终版并调用 `EvidenceChainGateway.anchor`；返回 `chainMode`, `txHash`, `blockNumber`, `pureChainMs`, `totalApiMs` | `blockchain_record`, `labor_contract`, `contract_version` |
| | `GET /api/v1/evidence/contracts/{contractId}` | `ADMIN_HR`, `EMPLOYEE`(参与) | 获取存证凭证与链上回执 | `blockchain_record` |
| | `GET /api/v1/evidence/health` | 全角色 | 探测当前 `chainMode`、网络名、区块高度/存证总数 | `EvidenceChainGateway` |
| **第三方验真** | `POST /api/v1/verify/file` | `VERIFIER`, `ADMIN_HR`, `EMPLOYEE` | `multipart/form-data` 上传 PDF + 可选 `contractNo`；Redis 幂等锁防重；返回 `verifyResult`, `uploadedFileHash`, `expectedFileHash`, `chainMode`, `pureVerifyMs`, `totalApiMs` | `verify_record`, `blockchain_record`, Redis |
| | `POST /api/v1/verify/hash` | 全角色 | 仅提交 `contractNo` 或 `fileHash` 做快速哈希核验 | `verify_record`, `blockchain_record` |
| | `GET /api/v1/verify/records` | 全角色（按权过滤） | 历史验真记录列表 | `verify_record` |
| **看板/审计/通知** | `GET /api/v1/dashboard/summary` | `ADMIN_HR`, `EMPLOYEE`, `VERIFIER` | 按角色聚合 KPI（HR 看板缓存 Redis 60s） | 多表 + Redis |
| | `GET /api/v1/audit-logs` | `ADMIN_HR` | 全链路操作审计日志（脱敏） | `audit_log` |
| | `GET /api/v1/notifications` | 全角色 | 当前用户站内通知列表（含未读数） | `notification` |
| | `POST /api/v1/notifications/{id}/read` | 全角色 | 标记单条/全部通知已读 | `notification` |

---

## 3. Redis 键空间设计（对齐 `gdap.redis.key-prefix: gdap`）

> **配置基线**：`application.yaml` 已定义 `gdap.redis.key-prefix: gdap`、`dashboard-ttl-seconds: 60`、`verify-lock-seconds: 5`；开发模式默认 `enabled=false`，预发/生产强制 `enabled=true`。

| 用途 | Redis Key 模式 | 数据结构 | TTL | 降级策略（`enabled=true` 时异常） |
| :--- | :--- | :---: | :--- | :--- |
| **JWT 黑名单（注销/踢下线）** | `gdap:auth:blacklist:{jti}` | `String` (`"1"`) | Token 剩余有效期（≤ 7200s） | **Fail-Closed**：鉴权拒绝，防止已注销 Token 复活 |
| **登录防爆破计数** | `gdap:auth:fail:{username}` | `String`（INCR 计数） | 15 分钟 | 记告警日志并限速 |
| **接口限流防重** | `gdap:rl:{scope}:{userIdOrIp}:{window}` | `String`（INCR + EXPIRE） | 1s ~ 60s（按接口配置） | 验真/上链等高开销接口默认 fail-safe 放行少量或提示繁忙 |
| **热点看板缓存** | `gdap:dash:summary:{role}:{companyId}` | `String`（JSON） | **60s**（写签署/上链时主动 `DEL`） | **Fail-Open**：回源 PGSQL 聚合查询 |
| **验真幂等锁** | `gdap:lock:verify:{userId}:{fileHash}` | `String`（`SET NX PX` 随机 value） | **5s**（释放用 Lua 校验 value） | 提示 `VERIFY_DUPLICATE_LOCK(1502)` 或降级依赖 DB 校验 |
| **上链防并发锁** | `gdap:lock:anchor:{contractId}` | `String`（`SET NX PX`） | 30s | 强依赖 DB 唯一键 `uk_blockchain_record_contract_version` 兜底 |

> [!NOTE]
> 上链幂等与终版唯一性**绝不能仅靠 Redis 锁保证**，最终裁决永远落在 PostgreSQL 唯一约束 + 智能合约 `exists` 防重校验上（纵深防御）。

---

## 4. 三角色前端路由与 `v3-admin-vite` 裁剪边界

### 4.1 当前前端底座核实 `[现状核实]`

`frontend/` 基于 **`v3-admin-vite` `5.2.0`**（Vue `3.5.39` + Vite `7.3.8` + TypeScript `5.9.3` + Element Plus `2.14.2` + Pinia `3.0.4` + `vue-router` `5.1.0` + `vxe-table` `4.6.25` + UnoCSS），目前 `frontend/src/pages/` 已精简至：
- `dashboard`、`error`（403/404）、`login`、`redirect`

### 4.2 规划业务路由与角色映射

| 路由路径 | 页面名称 | `meta.roles` | 核心交互组件 / 数据展示 |
| :--- | :--- | :--- | :--- |
| `/login` | 登录 & 验真用户自助注册 | 公共白名单 | 账号登录、跳转 `VERIFIER` 快速注册 |
| `/dashboard` | 角色化工作台 | 全角色 | 顶部显式展示 **`chainMode` 徽章**（本地仿真/FISCO 联盟链）；按角色渲染 HR/员工/验真 KPI 卡 |
| `/org/company` | 企业与部门管理 | `ADMIN_HR` | 企业公章配置、部门树 CRUD |
| `/org/users` | 员工账号管理 | `ADMIN_HR` | 用户新增/启停/角色查看 |
| `/templates` | 合同模板中心 | `ADMIN_HR` | 模板列表、HTML 富文本/预览、变量说明编辑 |
| `/contracts` | 合同管理列表 | `ADMIN_HR`, `EMPLOYEE` | 多状态筛选（8 态标签）、`chain_status` 徽章、批量发起入口 |
| `/contracts/create` | 发起新合同 | `ADMIN_HR` | 选模板、填参数、配置有序签署人（`sign_order`） |
| `/contracts/:id` | 合同详情与版本时间轴 | `ADMIN_HR`, `EMPLOYEE` | 在线 PDF 预览、历史版本下载、签署轨迹、一键上链与凭证弹窗（展示 `pureChainMs` / `totalApiMs`） |
| `/sign-tasks` | 我的签署待办 | `EMPLOYEE`, `ADMIN_HR` | `PENDING`/`COMPLETED` Tab、PDF 盖章位置预览、确认签署/拒签弹窗（防连点 loading） |
| `/evidence` | 区块链存证台账 | `ADMIN_HR` | 存证列表、交易哈希/区块高度/原始回执抽屉、失败重试按钮 |
| `/verify` | 第三方文件/哈希验真台 | `VERIFIER`, `ADMIN_HR`, `EMPLOYEE` | 拖拽上传 PDF + 可选合同号；四色结果横幅（`MATCHED`/`TAMPERED`/`NOT_FOUND`/`CHAIN_MISMATCH`）；双哈希逐字符高亮对比 |
| `/verify/records` | 验真历史记录 | 全角色 | 记录检索、结果筛选、导出简易核验报告（规划） |
| `/audit-logs` | 全链路审计日志 | `ADMIN_HR` | 按模块（合同/签署/存证/验证）、用户、时间段检索 |
| `/notifications` | 站内通知中心 | 全角色 | 未读筛选、一键全部已读、点击跳转对应合同/任务 |

### 4.3 `v3-admin-vite` 开源模板保留与裁剪清单

- **直接保留复用**：Layouts（侧边栏/顶栏/标签页）、`router/guard.ts` 动态权限守卫、`router/helper.ts`、`utils/request.ts`（只需适配 `code === 0` 与 Bearer Token）、Element Plus 主题/暗色模式、`403/404` 错误页。
- **需要删除/替换**：原模板演示 Mock 接口、与本平台无关的示例菜单/文案、`logo-text-*.png` 替换为 GDAP 平台品牌标识。
- **必须新增**：全局 **`ChainModeBadge` 组件**（常驻顶栏与存证凭证页，落实 **INV-05**）、PDF 预览组件（推荐浏览器原生 `<iframe src="blobUrl">` 或 `pdfjs-dist`）、双哈希对比高亮组件。
