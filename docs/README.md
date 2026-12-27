# GraduationProject 文档导航（PGSQL + Redis 版）

> **项目名称**：基于 FISCO BCOS 的劳动合同电子签署与可信存证平台（简称 **GDAP**）  
> **文档版本**：v1.0（2026-12-20，基于已拍板技术决议与当前工作区源码核实编写）  
> **适用读者**：项目负责人、指导教师/答辩评委、后端/合约/前端开发与联调人员

---

## 快速导航

| 编号 | 文档 | 核心内容 | 建议阅读时机 |
| :--- | :--- | :--- | :--- |
| 00 | [00-总览与阅读路线.md](./00-总览与阅读路线.md) | 项目目标、量化验收指标、**原方案 vs 新方案**技术决策变更表、术语表、分角色阅读路线 | 首次阅读 / 答辩提纲 |
| 01 | [01-业务闭环与角色权限.md](./01-业务闭环与角色权限.md) | 三角色（`ADMIN_HR` / `EMPLOYEE` / `VERIFIER`）权限矩阵、端到端状态机、《电子签名法》合规对照表 | 理解业务边界与用例 |
| 02 | [02-系统架构与关键不变量.md](./02-系统架构与关键不变量.md) | 四层混合架构图、签署-存证-验真时序图、**核心隐式不变量与防反例约束**、公网 DB RTT 延迟拆解 | 架构评审 / 排查隐患 |
| 03 | [03-数据库模型-PostgreSQL-13表.md](./03-数据库模型-PostgreSQL-13表.md) | 严格对齐图 4-3 语义的 13 张 PostgreSQL 表（4 大域）、ER 图、字段与类型映射、外键可空性修正、约束与索引缺口 | 建表 / Mapper 开发 |
| 04 | [04-智能合约与链上网关设计.md](./04-智能合约与链上网关设计.md) | 三份 Solidity 合约职责分离、防重防覆盖审查、`EvidenceChainGateway` 双模式契约、FISCO 2.x vs 3.x 风险与切换 | 合约部署 / 链上联调 |
| 05 | [05-后端API与前端页面映射.md](./05-后端API与前端页面映射.md) | REST API 契约、统一响应体、错误码、Redis 键空间设计、三角色前端路由与 `v3-admin-vite` 裁剪边界 | 前后端联调 / 接口验收 |
| 06 | [06-部署拓扑与风险清单.md](./06-部署拓扑与风险清单.md) | 本地与服务器 `123.206.122.210` 容器拓扑、安全边界与 SSH 隧道、验收与基准测试方案、**源材料模板残留与矛盾清理清单** | 部署上线 / 论文修正 / 答辩 |

---

## 事实与契约标注约定

为避免“已实现现状”与“待实现设计”混淆，本文档集统一使用以下标记：

- **`[已拍板]`**：项目负责人明确决议的技术方向（覆盖旧开题材料中的 MySQL / 无 Redis / Spring Boot 4.2.0 假设）。
- **`[现状核实]`**：直接核查当前工作区文件（如 `gdap/pom.xml`、`schema-postgresql.sql`、`*.sol`、`frontend/package.json`）及源毕业设计材料（`C:\Users\RruA\Desktop\毕业设计材料\`）得到的事实。
- **`[规划契约]`**：面向后续业务模块编码与前后端联调的目标规范，尚未全部落地为 Java/Vue 源码。
- **`[风险/缺口]`**：已在源码或源材料中发现的实际矛盾、约束缺失或安全/性能风险。

---

## 文档覆盖的关键核实基线

| 核实对象 | 路径 | 当前状态摘要 |
| :--- | :--- | :--- |
| 后端依赖配置 | `gdap/pom.xml` | JDK 21、Spring Boot `3.5.9`、MyBatis-Plus `3.5.12`、springdoc `2.8.9`、PDFBox `3.0.1`、jjwt `0.12.6`、FISCO SDK `2.9.1` |
| 后端配置 | `gdap/src/main/resources/application*.yaml` | PGSQL + Redis 占位符配置、`gdap.blockchain.mode`（dev=`local` / pre,prod=`fisco`）、本地文件存储 `gdap.storage.base-dir` |
| 数据库 DDL | `gdap/src/main/resources/db/schema-postgresql.sql` | 13 张 PostgreSQL 表完整建表脚本（无明文凭据） |
| 智能合约 | `gdap/src/main/resources/contracts/*.sol` | `RoleAccessControl.sol`、`ContractEvidenceStorage.sol`、`ContractEvidenceService.sol`（`pragma solidity ^0.6.10`） |
| 前端模板 | `frontend/package.json` | 基于 `v3-admin-vite` `5.2.0`（Vue `3.5.39` + TS `5.9.3` + Vite `7.3.8` + Element Plus `2.14.2` + Pinia `3.0.4`） |
| 毕业设计源材料 | `C:\Users\RruA\Desktop\毕业设计材料\` | 含任务书/开题报告/文献综述/外文翻译/PPT 样板，存在多处模板残留与日期/导师矛盾（详见 `06`） |

> [!WARNING]
> **安全红线**：本 `docs/` 目录下所有示例与配置片段均禁止出现真实服务器密码、JWT 密钥或带明文凭据的连接串，一律采用 `${ENV_VAR}` 占位符。
