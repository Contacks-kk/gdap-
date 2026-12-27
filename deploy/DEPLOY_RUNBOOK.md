# GDAP 部署与运维手册（Deploy Runbook）

> **安全红线声明**
> 1. 目标服务器 `123.206.122.210` 上**已运行现有 `aihot-*` 业务栈（`aihot-db-1` PostgreSQL 17、`aihot-redis-1` Redis 7、`aihot-caddy-1` Caddy 2 等）及 `redis-dev`**。任何部署、调试与回滚操作均**严禁停止、删除、重建或覆盖**现有容器及其数据卷。
> 2. 严禁在代码库、脚本、文档、日志或命令行历史中写入明文数据库密码、Redis 密码、JWT 密钥或区块链私钥。所有敏感配置仅存放于服务器本地 `deploy/.env`（权限 `600`）。

---

## 1. 服务器实测基线与已完成基础设施（已核实）

本节数据基于 `root@123.206.122.210` 实测（所有现有 `aihot-*` 容器与业务库均保持零中断、零改动）。

### 1.1 系统与硬件资源

| 检查项 | 实测结果 | 说明与评估 |
| :--- | :--- | :--- |
| 操作系统 | `CentOS Linux 7 (Core)` | 内核 `3.10.0-1160.119.1.el7.x86_64` / `x86_64` / `glibc 2.17`（CentOS 7 已 EOL，建议关注安全加固） |
| CPU | **4 vCPU** (`nproc=4`) | 满足 GDAP 应用容器构建与 4 节点 FISCO 运行需求 |
| 内存与 Swap | **总计 3.6 GiB**（含纯 4 节点 FISCO 后已用 **839 MiB**，**可用 2.4 GiB**）；**已配置 4.0 GiB 持久化 Swap**（`/swapfile`，`vm.swappiness=10`） | 已通过 `/etc/fstab` 与 `/etc/sysctl.d/99-gdap-swap.conf` 持久化；`gdap-backend` 限制 `mem_limit: 1024m` 与 `-Xms256m -Xmx512m` |
| 磁盘空间 (`/`) | **40 GiB 总计**，已用 **20 GiB**，**剩余 19 GiB**（52%，含 4 GiB `/swapfile` 与 `/opt/fisco`） | 已对 FISCO 节点开启 `level=warning`、`max_log_file_size=20MB` 及 7 天 cron 清理以保护磁盘 |
| Docker / Compose | `Docker 26.1.4` / `Docker Compose v2.27.1` | 原生支持 `docker compose` v2 编排与 `mem_limit` |
| 宿主机工具与防火墙 | `firewalld: inactive`；宿主机未安装 `nginx` / `java` / `git`；`crond: active` | 安全边界依赖云安全组 + 服务绑定内网/回环；镜像构建建议打包上传代码至 `/opt/gdap/repo` |
| 本机 SSH 免密 | **已通过 (`BatchMode=yes`)** | 可稳定建立日常巡检、部署上传与加密 SSH 隧道 |

### 1.2 现有 Docker 容器与网络拓扑（禁止触碰）

| 容器名 | 镜像 | 状态 | 接入网络 (内网 IP) | 宿主机端口暴露 | 与 GDAP 关系 |
| :--- | :--- | :--- | :--- | :--- | :--- |
| `aihot-db-1` | `postgres:17-bookworm` | Up 4 weeks (healthy) | `aihot_default` (`172.18.0.2`) | `0.0.0.0:5432`, `:::5432` (**高危公网暴露**) | **复用**：新建独立库 `gdap` 与账号 `gdap_app` |
| `aihot-redis-1` | `redis:7-alpine` | Up 2 weeks (healthy) | `aihot_default` (`172.18.0.3`) | 仅内网 `6379/tcp`（未暴露公网） | **复用**：使用 `db1` + `gdap` key 前缀隔离 |
| `aihot-caddy-1` | `caddy:2-alpine` (`v2.11.9`) | Up 7 days | `aihot_default` (`172.18.0.7`) | `0.0.0.0:80`, `0.0.0.0:443`, `:::80`, `:::443`, `443/udp` | **80/443 现有入口**（Caddyfile 挂载只读，站点为 `{$SITE_DOMAIN}`） |
| `aihot-go-api-1` | `myhot-go-backend:...` | Up 7 days (healthy) | `aihot_default` (`172.18.0.4`) | 仅内网 `3002/tcp` | 无关业务，严禁触碰 |
| `aihot-go-worker-1` | `myhot-go-backend:...` | Up 7 days | `aihot_default` (`172.18.0.6`) | 仅内网 `3002/tcp` | 无关业务，严禁触碰 |
| `aihot-web-1` | `myhot-web:...` | Up 7 days | `aihot_default` (`172.18.0.5`) | `127.0.0.1:3000->3000/tcp` | 无关业务，严禁触碰 |
| `redis-dev` | `public.ecr.aws/docker/library/redis` (`v8.12.0`) | Up 3 weeks | `bridge` (`172.17.0.2`) | `0.0.0.0:6379->6379/tcp` (**公网暴露**) | **不接入**；无关开发容器，建议负责人排查是否可关闭公网暴露 |

### 1.3 PostgreSQL / Redis / FISCO BCOS 关键参数实测

| 组件 | 实测详情 | 对 GDAP 部署的直接影响 |
| :--- | :--- | :--- |
| PostgreSQL (`aihot-db-1`) | 版本 `PostgreSQL 17.11 (Debian 17.11-1.pgdg12+2)`；`SHOW ssl;` = **`off`**；现有登录角色：`aihot` (**super=true**)、`aihot_reader`、**`gdap_app`（已完成最小权限初始化）**；专用库 **`gdap` 已创建并导入 13 张表及种子数据** | 1. 凭据保存在服务器 `/root/.gdap-secrets`（`chmod 600`，严禁明文入库或打印）。<br>2. 因 `ssl=off`，部署须保持 `DB_SSLMODE=prefer`（或 `disable`），且仅通过 `aihot_default` 内网互通。 |
| Redis (`aihot-redis-1`) | 版本 `Redis 7.4.12`；仅内网 `172.18.0.3:6379`；`requirepass` = **`empty`**；Keyspace 仅 `db0` 有数据（`30 keys`） | 1. `REDIS_HOST=aihot-redis-1`、`REDIS_DB=1`（与 `aihot` 的 `db0` 隔离）、`REDIS_PASSWORD=`（留空）。<br>2. 宿主机 `127.0.0.1:6379` 指向的是无关容器 `redis-dev`，**不可混淆**。 |
| FISCO BCOS 2.x | **已部署纯 4 节点 FISCO BCOS `v2.9.1`**（静态链接，无 WeBASE-Front），位于 `/opt/fisco/nodes/127.0.0.1/`；4 进程合计实测 RSS 仅约 **69 MiB**；监听收敛至 `p2p=127.0.0.1:30300..30303`、`jsonrpc=127.0.0.1:8545..8548`、`channel=172.17.0.1:20200..20203`（零公网监听） | 1. 与 `fisco-bcos-java-sdk:2.9.1` 协议 100% 匹配。<br>2. `gdap-backend` 直接挂载 `/opt/fisco/nodes/127.0.0.1/sdk:/app/fisco-conf:ro` 并通过 `host.docker.internal:20200` 连接（详见第 5.4 节）。 |

---

## 2. SSH 免密接入验证

本机公钥已授权至 `root@123.206.122.210`，日常只读巡检可通过以下非交互命令验证连通性：

```powershell
ssh -o BatchMode=yes -o ConnectTimeout=10 root@123.206.122.210 "echo OK && hostname"
```

---

## 3. 本地开发通过 SSH 隧道安全连接服务器 PGSQL / Redis / FISCO

> **重要提醒**：
> 1. 即使当前 `5432` 公网可达，本地开发仍应始终使用 SSH 加密隧道，切勿直连公网 IP。
> 2. 服务器上的 **`aihot-redis-1` 未映射宿主机端口**，而宿主机 `6379` 映射的是无关容器 `redis-dev`；因此隧道转发 Redis 时，目标必须指向 `aihot-redis-1` 在 `aihot_default` 上的内网 IP **`172.18.0.3:6379`**（若容器重建导致 IP 变化，可先用 `docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' aihot-redis-1` 只读核对）。
> 3. 服务器上的 FISCO BCOS 2.9.1 `node0` 将 `channel` 端口收敛在宿主机 `docker0` 网桥 **`172.17.0.1:20200`**（非公网），本地开发经 SSH 隧道转发至本机 `127.0.0.1:20200` 即可直连真实 4 节点链（如需本地调试 JSON-RPC 也可按需追加 `-L 127.0.0.1:8545:127.0.0.1:8545`）。

### 3.1 一条命令建立本地开发隧道（PG + 内网 Redis + FISCO 20200）

```powershell
# 本地 15432 -> aihot-db-1 (172.18.0.2:5432, gdap 库)
# 本地 16379 -> aihot-redis-1 (172.18.0.3:6379, 使用 db1 隔离)
# 本地 20200 -> 宿主机 FISCO BCOS 2.9.1 node0 channel (172.17.0.1:20200)
ssh -N -L 127.0.0.1:15432:172.18.0.2:5432 -L 127.0.0.1:16379:172.18.0.3:6379 -L 127.0.0.1:20200:172.17.0.1:20200 -o ServerAliveInterval=30 -o ServerAliveCountMax=3 root@123.206.122.210
```

### 3.2 本地启动后端时的环境变量示例（PowerShell 会话级，不落盘）

```powershell
$env:SPRING_PROFILES_ACTIVE = "dev"
$env:SERVER_PORT = "8080"
$env:DB_HOST = "127.0.0.1"
$env:DB_PORT = "15432"
$env:DB_NAME = "gdap"
$env:DB_SSLMODE = "prefer"
$env:DB_USERNAME = "gdap_app"
# 登录服务器查看 /root/.gdap-secrets 获取 DB_PASSWORD，仅在当前会话注入，勿提交或写入仓库
$env:DB_PASSWORD = "<从服务器 /root/.gdap-secrets 读取，勿提交>"
$env:REDIS_ENABLED = "true"
$env:REDIS_HOST = "127.0.0.1"
$env:REDIS_PORT = "16379"
$env:REDIS_DB = "1"
$env:REDIS_PASSWORD = ""
$env:JWT_SECRET = "<本地开发至少32字符随机串>"
$env:GDAP_STORAGE_DIR = "./data/storage"
# 联调真实链时设为 fisco，并从服务器安全拷贝 /opt/fisco/nodes/127.0.0.1/sdk/* 至本地未跟踪目录（严禁提交 Git）
$env:BLOCKCHAIN_MODE = "local"
$env:FISCO_GROUP_ID = "1"
$env:FISCO_PEERS = "127.0.0.1:20200"
$env:FISCO_CERT_PATH = "<本地未跟踪的 fisco-sdk 证书目录>"
$env:FISCO_CONTRACT_ADDRESS = "<已部署的 ContractEvidenceService 合约地址>"
```

---

## 4. PostgreSQL 独立库与 13 张业务表（已完成初始化 + 凭据安全读取指引）

> **当前状态**：
> - 已在现有 `aihot-db-1`（PostgreSQL 17.11，超管 `aihot`）中**完成创建**最小权限账号 `gdap_app`（`NOSUPERUSER / NOCREATEDB / NOCREATEROLE / NOINHERIT / NOREPLICATION / CONNECTION LIMIT 30`）与独立业务库 `gdap`（`OWNER = gdap_app`，已回收 `PUBLIC` 连接与 `public` schema 权限）。
> - 已使用 `gdap_app` 账号按 `ON_ERROR_STOP=1` 导入 `schema-postgresql.sql` 与 `data-init-postgresql.sql`，校验 **13 张业务表** 及种子数据（`sys_company=1`、`sys_department=3`、`sys_user=3`、`contract_template=1`）均已就绪；`aihot` (46 表) / `aihot_v2` (61 表) / `aihot_v2_test` (67 表) 与 `aihot-db-1` 容器状态全程未受影响。

### 4.1 凭据存放位置与安全读取指引（严禁打印明文到日志/聊天/Git）

服务器数据库凭据仅保存在宿主机 **`/root/.gdap-secrets`**（权限 `600`，属主 `root:root`），内含 `DB_NAME`、`DB_USERNAME`、`DB_PASSWORD` 三个键值对：

```bash
# 1. 仅在服务器 root 交互终端核对权限（应为 -rw-------）
ls -la /root/.gdap-secrets

# 2. 需要将 DB_PASSWORD 注入 deploy/.env 时，推荐直接通过 shell 读取写入（避免在终端回显或进入历史记录）：
(
  umask 077
  set -a
  source /root/.gdap-secrets
  set +a
  # 示例：在服务器本地交互编辑 deploy/.env 或通过 python/awk 原地替换 DB_PASSWORD=CHANGE_ME
  python3 -c '
import os, pathlib
p = pathlib.Path("/opt/gdap/repo/deploy/.env")
lines = p.read_text(encoding="utf-8").splitlines()
out = [f"DB_PASSWORD={os.environ[\"DB_PASSWORD\"]}" if l.startswith("DB_PASSWORD=") else l for l in lines]
p.write_text("\n".join(out) + "\n", encoding="utf-8")
'
  chmod 600 /opt/gdap/repo/deploy/.env
)
```

> 提示：如需人工查看密码用于本地开发隧道临时注入，请在受控的个人 SSH 交互终端手动执行 `less /root/.gdap-secrets` 阅后即退出，**切勿粘贴到工单、聊天记录、提交记录或日志文件**。

### 4.2 备份参考：重建或离线环境初始化 SQL 模板（仅灾备参考，勿对现网重复 DROP）

先在服务器上交互进入 `aihot-db-1` 的 `psql`（注意超级用户为 `-U aihot`）：

```bash
docker exec -it aihot-db-1 psql -U aihot -d postgres
```

在 `psql` 中粘贴执行（先在本地用 `openssl rand -base64 24` 生成高强度随机密码并替换 `CHANGE_ME_STRONG_PASSWORD`）：

```sql
-- 1. 创建最小权限登录角色（无 SUPERUSER / CREATEDB / CREATEROLE / REPLICATION）
CREATE ROLE gdap_app WITH
    LOGIN
    NOSUPERUSER
    NOCREATEDB
    NOCREATEROLE
    NOINHERIT
    NOREPLICATION
    CONNECTION LIMIT 30
    PASSWORD 'CHANGE_ME_STRONG_PASSWORD';

-- 2. 创建独立业务库 gdap（UTF8）并归属 gdap_app
CREATE DATABASE gdap
    WITH OWNER = gdap_app
    ENCODING = 'UTF8';

-- 3. 回收 PUBLIC 对 gdap 库的默认连接权限，仅授予 gdap_app
REVOKE ALL ON DATABASE gdap FROM PUBLIC;
GRANT CONNECT, TEMPORARY ON DATABASE gdap TO gdap_app;

-- 4. 切换至 gdap 库收紧 public schema 权限（PostgreSQL 15+ 默认收紧 PUBLIC，显式授权给 gdap_app）
\c gdap
REVOKE ALL ON SCHEMA public FROM PUBLIC;
GRANT USAGE, CREATE ON SCHEMA public TO gdap_app;
ALTER DEFAULT PRIVILEGES FOR ROLE gdap_app IN SCHEMA public
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO gdap_app;
ALTER DEFAULT PRIVILEGES FOR ROLE gdap_app IN SCHEMA public
    GRANT USAGE, SELECT ON SEQUENCES TO gdap_app;
```

### 4.3 导入 DDL 并核验 13 张业务表

将仓库中的 PostgreSQL 建表脚本与初始化脚本依次导入 `gdap` 库（路径：`gdap/src/main/resources/db/schema-postgresql.sql` 与 `gdap/src/main/resources/db/data-init-postgresql.sql`）：

```bash
# 以最小权限账号 gdap_app 身份导入（遇到首个错误即中止；容器内按 pg_hba 提示输入 gdap_app 密码或通过 PGPASSWORD 会话导入）
docker exec -i aihot-db-1 psql -h 127.0.0.1 -v ON_ERROR_STOP=1 -U gdap_app -d gdap < /opt/gdap/repo/gdap/src/main/resources/db/schema-postgresql.sql
docker exec -i aihot-db-1 psql -h 127.0.0.1 -v ON_ERROR_STOP=1 -U gdap_app -d gdap < /opt/gdap/repo/gdap/src/main/resources/db/data-init-postgresql.sql
```

### 4.4 13 张表完整性检查命令（只读校验）

```bash
# 1. 校验 public schema 下业务表总数应为 13
docker exec aihot-db-1 psql -U aihot -d gdap -c "
SELECT count(*) AS table_count
FROM information_schema.tables
WHERE table_schema = 'public' AND table_type = 'BASE TABLE';
"

# 2. 列出所有表名与索引数量
docker exec aihot-db-1 psql -U aihot -d gdap -c "
SELECT
  t.tablename AS table_name,
  (SELECT count(*) FROM pg_indexes i WHERE i.schemaname = 'public' AND i.tablename = t.tablename) AS index_count
FROM pg_tables t
WHERE t.schemaname = 'public'
ORDER BY t.tablename;
"

# 3. 校验外键与唯一约束
docker exec aihot-db-1 psql -U aihot -d gdap -c "
SELECT conrelid::regclass AS table_name, conname AS constraint_name, contype
FROM pg_constraint
WHERE connamespace = 'public'::regnamespace
ORDER BY table_name, contype, conname;
"
```

---

## 5. 服务器上线部署步骤

### 5.1 准备部署目录、配置与环境说明

```bash
# 1. 创建项目工作目录（FISCO 2.9.1 SDK 证书目录已在 /opt/fisco/nodes/127.0.0.1/sdk 就绪，无需另建）
mkdir -p /opt/gdap/repo

# 2. 同步代码到 /opt/gdap/repo（注意：宿主机未安装 git，推荐从开发机通过 scp/rsync/tar+ssh 打包上传 gdap/、frontend/、deploy/）
cd /opt/gdap/repo

# 3. 生成生产环境变量文件并严格限制权限
cp deploy/.env.example deploy/.env
chmod 600 deploy/.env
# 编辑 deploy/.env：
#   - JAVA_OPTS=-Xms256m -Xmx512m -XX:+UseG1GC（已预填对齐）
#   - INFRA_DOCKER_NETWORK=aihot_default（已预填实测值）
#   - DB_HOST=aihot-db-1、DB_NAME=gdap、DB_USERNAME=gdap_app、DB_SSLMODE=prefer（已预填实测值）
#   - DB_PASSWORD=<按第 4.1 节从 /root/.gdap-secrets 安全写入，严禁打印>
#   - REDIS_HOST=aihot-redis-1、REDIS_DB=1、REDIS_PASSWORD=""（留空，已预填实测值）
#   - JWT_SECRET=<使用 openssl rand -base64 48 生成>
#   - FISCO_PEERS=host.docker.internal:20200、FISCO_HOST_CONF_DIR=/opt/fisco/nodes/127.0.0.1/sdk（已预填实测值）
#   - FISCO_CONTRACT_ADDRESS=<部署 Solidity 合约并执行 setLogicContract 后填入>
```

> - **Linux 容器中文 PDF 渲染（已修复）**：
>   - `Dockerfile.backend` 运行阶段已切换为 `eclipse-temurin:21-jre-jammy`（Ubuntu 22.04 `glibc`，同时兼容 `fisco-bcos-java-sdk` Netty TLS 原生库），并内置轻量 TrueType 中文字体包 `fonts-wqy-zenhei`（`/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc`，约 16 MB）。
>   - **技术说明**：Apache PDFBox 3.0.1 的 `PDType0Font.load(doc, ttf, true)` 子集嵌入器依赖 TrueType `glyf` 表；Debian/Ubuntu 的 `fonts-noto-cjk`（`NotoSansCJK-Regular.ttc`）为 OpenType CFF 轮廓（不含 `glyf` 表），在 PDFBox 3.0.1 子集嵌入时会失败并回退至 ASCII 转义模式；`fonts-wqy-zenhei` 为标准 TrueType `glyf` 字体且与 `PdfStampService.SYSTEM_CJK_FONT_CANDIDATES` 完全对齐，可确保中文合同正文与签章无乱码、无 `\uXXXX` 回退。
>   - 通过环境变量 `GDAP_PDF_CJK_FONT_PATH=/usr/share/fonts/truetype/wqy/wqy-zenhei.ttc` 显式注入（可在 `.env` 按需覆写其他 `.ttf`/`.ttc` 路径，或设为 `NONE` 禁用）。
> - **`DB_SSLMODE` 实测对齐与风险说明**：
>   - 实测 `aihot-db-1` 的 `SHOW ssl` 为 **`off`**。`application-prod.yaml` 默认 `sslmode=require` 会在启动时触发 `The server does not support SSL` 报错。
>   - 模板默认改为 `DB_SSLMODE=prefer`（当前自动回退非 TLS 建连，待管理员后续开启 PG TLS 后自动升级为加密连接）；若希望省去每次建连的 SSL 探测往返，可改为 `DB_SSLMODE=disable`。
>   - **安全风险提示**：`ssl=off` 时数据库链路为明文传输（虽 `scram-sha-256` 保护口令本身不裸传，但 SQL 与返回数据未加密）；因此容器必须仅经 `aihot_default` 内部网桥访问 `aihot-db-1`，并尽快在云安全组封堵公网 `5432`。
> - **前端构建依赖说明**：前端使用 **npm + `package-lock.json`**，`Dockerfile.frontend` 通过 `npm ci && npm run build` 构建（默认 `NPM_REGISTRY=https://registry.npmmirror.com`）。

### 5.2 编排校验、串行镜像构建与启动（低内存平稳构建）

> **低内存构建注意**：尽管服务器已配置 **4.0 GiB 持久化 Swap (`vm.swappiness=10`)**，物理内存仍为 3.6 GiB（可用 2.4 GiB）。**仍建议按下方顺序串行构建前后端镜像**，避免 Maven 与 Vite 同时触发大量换页影响现有 `aihot-*` 与 FISCO 节点延迟。

```bash
cd /opt/gdap/repo

# 1. 静态校验 Compose 展开结果（不启动容器，确认只包含 gdap-backend 与 gdap-frontend）
docker compose -f deploy/docker-compose.app.yml --env-file deploy/.env config --services
# 期望输出且仅输出：
#   gdap-backend
#   gdap-frontend

# 2. 串行构建镜像并打版本标签（便于回滚）
export APP_TAG=$(date +%Y%m%d-%H%M)
docker compose -f deploy/docker-compose.app.yml --env-file deploy/.env build gdap-backend
docker compose -f deploy/docker-compose.app.yml --env-file deploy/.env build gdap-frontend

# 3. 启动本项目两个应用容器（不会触碰任何外部容器）
docker compose -f deploy/docker-compose.app.yml --env-file deploy/.env up -d --remove-orphans
```

### 5.3 公网 80/443 接入方案（对接现有 `aihot-caddy-1`）

实测服务器**未安装宿主机 Nginx**，公网 `80`/`443` 端口由现有容器 **`aihot-caddy-1`**（`caddy:2-alpine` v2.11.9，位于 `aihot_default`，当前 `/etc/caddy/Caddyfile` 仅代理 `{$SITE_DOMAIN}`）占用。

`gdap-frontend` 默认仅暴露宿主机回环 `127.0.0.1:18080`，且按最小权限原则**不接入 `aihot_default`**（不直接接触 DB/Redis 网络）。接入公网 HTTPS 时提供两种方案，**均需负责人确认后修改宿主机侧 Caddyfile 并热重载 `aihot-caddy-1`**：

- **方案 1（推荐，保持 DB/Redis 网络隔离）**：
  1. 在 `deploy/.env` 中将 `APP_BIND_IP` 设为 `aihot_default` 网关 IP（`172.18.0.1`，仅容器网桥可达，非公网监听），保持 `APP_HTTP_PORT=18080`；
  2. 在 `aihot-caddy-1` 挂载的宿主机 Caddyfile 中新增独立站点块（Caddy 自动签发 Let's Encrypt HTTPS 证书）：
     ```caddyfile
     gdap.example.com {
         reverse_proxy 172.18.0.1:18080 {
             header_up Host {host}
             header_up X-Real-IP {remote_host}
             header_up X-Forwarded-Proto {scheme}
         }
     }
     ```
  3. 仅在确认无语法错误后热重载 Caddy（不重建容器）：
     ```bash
     docker exec aihot-caddy-1 caddy validate --config /etc/caddy/Caddyfile
     docker exec aihot-caddy-1 caddy reload --config /etc/caddy/Caddyfile
     ```
- **方案 2（临时演示/无域名场景）**：保持 `APP_BIND_IP=127.0.0.1`，由演示终端通过 SSH 隧道 `ssh -L 18080:127.0.0.1:18080 root@123.206.122.210` 本地浏览器访问 `http://127.0.0.1:18080`，完全不改动现有 `aihot-caddy-1`。

### 5.4 宿主机纯 4 节点 FISCO BCOS 2.9.1 联盟链运维与对接（已部署，无 WeBASE-Front）

#### A. 实测部署架构与安全收敛基线

已在 `123.206.122.210` 上完成**纯 4 节点 FISCO BCOS `v2.9.1`** 部署（严格未安装 WeBASE-Front，与项目 `fisco-bcos-java-sdk:2.9.1` 协议完全匹配）：

| 项目 | 实测配置 | 安全与资源说明 |
| :--- | :--- | :--- |
| 节点目录 | `/opt/fisco/nodes/127.0.0.1/` (`node0`–`node3`) | 静态编译二进制 `/opt/fisco/fisco-bcos`（不改动 CentOS 7 系统库） |
| 实测内存占用 | **4 进程合计 ~69 MiB RSS**（单节点 ~17–18 MiB） | 叠加 4.0 GiB 持久化 Swap 后宿主机可用内存仍保持 **2.4 GiB** |
| P2P 监听 | `127.0.0.1:30300` – `30303` | 仅本机回环互通，零公网暴露 |
| JSON-RPC 监听 | `127.0.0.1:8545` – `8548` | 仅本机回环可访问（远程运维请走 SSH 隧道） |
| Channel 监听 | `172.17.0.1:20200` – `20203` (`docker0` 网桥) | **零 `0.0.0.0` 公网暴露**；同时允许 `gdap-backend` 容器经 `host.docker.internal:20200` 直连、也允许本地开发经 SSH 隧道转发 `172.17.0.1:20200` |
| SDK 证书目录 | `/opt/fisco/nodes/127.0.0.1/sdk/` (`ca.crt` / `sdk.crt` / `sdk.key`) | 权限已收敛为 `root:10001`、目录 `750`、证书 `644`、`sdk.key` `640`，由 `docker-compose.app.yml` 以 `:ro` 挂载至容器 `/app/fisco-conf` |
| 日志大小与保留策略 | 各节点 `config.ini`: `level=warning`、`max_log_file_size=20` (MB)；每日定时任务 `/etc/cron.d/gdap-fisco-log-cleanup`（03:15 清理 >7 天 `log_*.log`） | 防止 PBFT 空闲心跳日志撑满 19 GiB 剩余根分区 |

#### B. 4 节点链日常查看、探活与启停命令

```bash
# 1. 启动 / 停止全部 4 个节点
bash /opt/fisco/nodes/127.0.0.1/start_all.sh
bash /opt/fisco/nodes/127.0.0.1/stop_all.sh

# 2. 查看 4 个节点进程与真实 RSS 内存占用
ps -eo pid,user,rss,vsz,%mem,cmd | grep '[f]isco-bcos'

# 3. 核验监听地址（确认无 0.0.0.0 / ::: 公网暴露）
ss -tlnp | grep fisco-bcos

# 4. JSON-RPC 探活（版本、块高、共识节点数）
curl -fsS -X POST http://127.0.0.1:8545 -H 'Content-Type: application/json' \
  --data '{"jsonrpc":"2.0","method":"getClientVersion","params":[],"id":1}'; echo
curl -fsS -X POST http://127.0.0.1:8545 -H 'Content-Type: application/json' \
  --data '{"jsonrpc":"2.0","method":"getBlockNumber","params":[1],"id":2}'; echo
curl -fsS -X POST http://127.0.0.1:8545 -H 'Content-Type: application/json' \
  --data '{"jsonrpc":"2.0","method":"getConsensusStatus","params":[1],"id":3}' | head -c 400; echo

# 5. 查看最近告警/错误日志与磁盘占用
du -sh /opt/fisco/nodes/127.0.0.1/node*/log
tail -n 30 /opt/fisco/nodes/127.0.0.1/node0/log/log_*.log
```

#### C. 合约部署与 `deploy/.env` 对接说明

1. 使用 FISCO BCOS 2.x 控制台（或本地经第 3.1 节 SSH 隧道连 `127.0.0.1:20200`，使用从 `/opt/fisco/nodes/127.0.0.1/sdk/` 拷贝的证书，**严禁将私钥提交 Git**）依次部署：
   - `gdap/src/main/resources/contracts/ContractEvidenceStorage.sol`
   - `gdap/src/main/resources/contracts/ContractEvidenceService.sol`（传入 Storage 合约地址）
   - 在 `ContractEvidenceStorage` 上调用 `setLogicContract(<ContractEvidenceService地址>)` 完成写权限绑定。
2. 将 `ContractEvidenceService` 地址填入服务器 `deploy/.env`（其余 FISCO 参数在 `.env.example` 中已对齐实测值）：
   ```env
   BLOCKCHAIN_MODE=fisco
   BLOCKCHAIN_NETWORK=FISCO-BCOS-2.x
   FISCO_GROUP_ID=1
   FISCO_PEERS=host.docker.internal:20200
   FISCO_HOST_CONF_DIR=/opt/fisco/nodes/127.0.0.1/sdk
   FISCO_CERT_PATH=/app/fisco-conf
   FISCO_CONTRACT_ADDRESS=0x<已部署的ContractEvidenceService合约地址>
   FISCO_USE_SM_CRYPTO=false
   ```
   - 说明：`FiscoBcos2EvidenceGateway` 通过 `certPath`（`/app/fisco-conf`）建立 TLS 信道，交易签名密钥对默认由 `fisco-bcos-java-sdk` `CryptoSuite` 生成；`FISCO_ACCOUNT_PEM_PATH` 为预留项，当前可留空。
   - 如需首轮先验证 PG/Redis/PDF 签章全链路再切真链，可临时设 `BLOCKCHAIN_MODE=local`，合约就绪后切回 `fisco` 即可。

---

## 6. 健康检查与上线验证

```bash
# 1. 查看本项目两个容器状态与健康状态（均应为 Up (healthy)）
docker compose -f deploy/docker-compose.app.yml --env-file deploy/.env ps

# 2. 验证前端容器健康探针、首页 HTML 与经 Nginx 反代的后端公开健康端点 GET /api/health
curl -i http://127.0.0.1:18080/healthz
curl -I http://127.0.0.1:18080/
curl -fsS http://127.0.0.1:18080/api/health

# 3. 验证后端容器内健康端点、中文字体加载日志及无启动异常
docker exec gdap-backend curl -fsS http://127.0.0.1:8080/api/health
docker exec gdap-backend ls -lh /usr/share/fonts/truetype/wqy/wqy-zenhei.ttc
docker logs --tail 100 gdap-backend | grep -E "PDF CJK font|Started GdapApplication|ERROR|WARN" || true

# 4. 验证后端容器与现有 aihot-db-1 / aihot-redis-1 网络层互通
docker exec gdap-backend sh -c 'nc -zv "$DB_HOST" "$DB_PORT" && nc -zv "$REDIS_HOST" "$REDIS_PORT"'

# 5. 验证存储卷可写（非 root 用户 gdap UID 10001）与 FISCO 证书只读挂载
docker exec gdap-backend id
docker exec gdap-backend test -w /app/data/storage && echo "STORAGE_WRITABLE_OK"
docker exec gdap-backend ls -la /app/fisco-conf
```

---

## 7. 安全回滚步骤

### 7.1 应用层快速回滚（绝不影响现有 `aihot-*` / `aihot-db-1` / `aihot-redis-1`）

1. **按历史镜像标签回滚**（推荐）：
   ```bash
   cd /opt/gdap/repo
   docker images | grep -E '^gdap-(backend|frontend)'
   APP_TAG=<PREVIOUS_STABLE_TAG> docker compose -f deploy/docker-compose.app.yml --env-file deploy/.env up -d --no-build
   ```
2. **紧急下线本项目应用容器**：
   ```bash
   docker compose -f deploy/docker-compose.app.yml --env-file deploy/.env down
   # 注意：严禁加 -v 参数，否则会删除 gdap_storage 持久化卷中的合同 PDF 与签名图！
   ```

### 7.2 数据库变更前备份与逻辑回滚

每次执行破坏性表结构变更前，仅对 `gdap` 单库做逻辑备份（切勿使用 `pg_dumpall` 干扰 `aihot` 业务库）：

```bash
mkdir -p /opt/gdap/backups && chmod 700 /opt/gdap/backups
docker exec aihot-db-1 pg_dump -U aihot -d gdap -Fc > /opt/gdap/backups/gdap_$(date +%Y%m%d-%H%M).dump
```

恢复时仅恢复 `gdap` 库：

```bash
docker exec -i aihot-db-1 pg_restore -U aihot -d gdap --clean --if-exists < /opt/gdap/backups/gdap_<TIMESTAMP>.dump
```

---

## 8. 公网安全加固建议（基于实测的高优先级事项）

1. **[P0 - 立即处理] 关闭公网 `5432` 与 `6379` 暴露**
   - 实测 `aihot-db-1` 暴露 `0.0.0.0:5432`（且 `ssl=off`），`redis-dev` 暴露 `0.0.0.0:6379`，同时宿主机 `firewalld` 处于 `inactive` 状态。
   - 请立即在云厂商安全组移除 `0.0.0.0/0` 对 `5432` 与 `6379` 的入站放行规则；本地开发统一改走第 3 节 SSH 隧道。
   - 确认无外部依赖后，可在后续维护窗口排查 `redis-dev` 是否为遗留测试容器，以及是否将 `aihot-db-1` 端口收敛为仅容器内网或 `127.0.0.1`。
2. **[P0 - 立即核查] 中间件鉴权与传输安全**
   - 实测 `aihot-redis-1` 当前 `requirepass` 为 `empty`；虽仅在 `aihot_default` 内网监听未对公网暴露，但仍建议评估在维护窗口启用强密码（同步更新 `aihot` 与 `gdap` 配置）。
   - 实测 `aihot-db-1` 远程 `pg_hba` 已启用 `scram-sha-256`，但 `ssl=off`；在安全组封堵公网 `5432` 后，建议长期规划开启 PG TLS 并将 `DB_SSLMODE` 升回 `require`。
   - 确认生产 `JWT_SECRET` 使用 `openssl rand -base64 48` 生成的高熵随机值，严禁入库。
3. **[P1 - 尽快处理] SSH 与旧版系统安全加固**
   - 免密公钥已验证可用，建议关闭 SSH 密码登录（`PasswordAuthentication no`），并在云安全组限制 `22` 端口来源 IP；
   - 服务器当前为 `CentOS Linux 7 (Core)` + `OpenSSH 7.4`（已过上游 EOL 周期），建议评估系统升级或迁移规划。
4. **[P1 - 上线同步] 应用层防线与资产备份**
   - 保持 `SPRINGDOC_ENABLED=false`，关闭生产 Swagger 文档暴露；
   - 通过 `aihot-caddy-1` 强制 HTTPS（TLS 1.2/1.3）；
   - 定期备份 `gdap` 数据库与 `gdap_storage` 持久化卷（电子合同 PDF 与签章图属于核心存证资产）。

---

## 9. 基础设施落地进度与剩余上线动作清单

| 编号 | 事项 | 当前状态 | 需负责人确认/执行的动作 |
| :--- | :--- | :--- | :--- |
| 1 | 宿主机 4.0 GiB 持久化 Swap | **已完成** | 已启用 `/swapfile` (4G) + `/etc/fstab` + `vm.swappiness=10` (`/etc/sysctl.d/99-gdap-swap.conf`) |
| 2 | 初始化 `gdap` 库与 `gdap_app` 账号 + 13 张表 | **已完成** | 已创建 `gdap_app` / `gdap` 并导入 13 张表与种子数据；凭据存放于 `/root/.gdap-secrets` (`chmod 600`) |
| 3 | 纯 4 节点 FISCO BCOS 2.9.1 部署与日志收敛 | **已完成** | 已运行于 `/opt/fisco/nodes/127.0.0.1`（~69 MiB RSS，无 WeBASE-Front），channel 收敛至 `172.17.0.1:20200..20203`，SDK 证书 `root:10001` 就绪，7 天日志清理 cron 已生效 |
| 4 | 部署 Solidity 智能合约并绑定逻辑合约 | **待执行** | 部署 `ContractEvidenceStorage.sol` 与 `ContractEvidenceService.sol`，调用 `setLogicContract`，将合约地址写入 `deploy/.env` |
| 5 | 公网 `5432` / `6379` 安全收敛 | **待处理（P0）** | 立即在云安全组收口 `5432`/`6379` 公网访问，并核查 `redis-dev` 容器去留 |
| 6 | 域名与 `aihot-caddy-1` HTTPS 反代配置 | **待确认** | 确认是否分配域名并在宿主机 Caddyfile 新增站点块反代 `172.18.0.1:18080`，或先经 SSH 隧道访问 `127.0.0.1:18080` |
| 7 | 代码上传、`deploy/.env` 填充与应用容器上线 | **待执行** | 上传代码至 `/opt/gdap/repo`，按第 4.1 节从 `/root/.gdap-secrets` 填充 `DB_PASSWORD`、生成 `JWT_SECRET`、填合约地址后按第 5.2 节串行构建启动 |
