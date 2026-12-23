# 优脉云跨境 ERP V2.0（Youmai Cross-Border ERP）

> 面向中小跨境出口卖家（**Amazon US / TikTok Shop US / Shopee SG + 第三方海外仓模式**）的企业级全链路自研跨境电商 ERP + AI 智能经营助手。  
> 严格遵循 **SDD（Spec-Driven Development）** 规范设计与开发，覆盖「**国内采购与头程清关入库 → 智能补货预测 → 多平台接单与防超卖锁库 → COLA 状态机履约与尾程追踪 → 售后退货 RMA 质检红冲 → 多币种财务对账 → ECharts BI 决策大屏 & AI 智能助手**」全闭环。

---

## 一、全链路业务架构

```text
[上游备货供应链]                    [中游交易履约中台]                        [下游售后与智能决策]
国内工厂/供应商 ──▶ 采购单(PO)      Amazon / TikTok / Shopee               跨境售后 RMA (Amazon 48h预警)
                       │                   │ (HMAC验签/标准化/幂等)             │
               移动加权平均成本             ▼                                   ▼
                       │           海外仓共享库存镜像                       海外仓退货质检
                       ▼           (Redis Lua 原子预占防超卖)              良品重上架 / 残次隔离
             头程海空运备货单               │                                   │
             (体积重计费/一次清关)          ▼                                   ▼
                       │           COLA 状态机履约 & 动态分仓              财务负向 REFUND 红冲
                       └──签收入库──▶ 推单海外仓 & 尾程轨迹追踪 ──▶ 多币种财务对账 ──▶ ECharts BI 大屏
                                           │                                   │
                              [智能补货预测引擎 (DOS)]              [AI 跨境智能助手 (RAG + 5只读@Tool)]
```

---

## 二、核心技术栈与开源组件复用

| 层级 | 核心技术与开源组件 | 解决的真实业务痛点 |
|---|---|---|
| **后端基座** | Spring Boot `3.5.7` · Java `17+` · MyBatis-Plus `3.5.15` · Knife4j `4.5.0` · Hutool `5.8.48` · Spring AOP | 10 模块清晰分层、JWT 登录/注册、4 角色 RBAC + 店铺级数据隔离、全局 `@AuditAction` 敏感操作审计 |
| **状态机与防超卖** | **Alibaba COLA StateMachine `4.3.2`** + DB 条件乐观锁 + **Redis Lua 原子脚本** | 杜绝订单并发跳状态/错发；多平台共享海外仓实物镜像，250 并发抢 100 件实测 **0 超卖、0 重扣、最高 796 QPS** |
| **高可用与调度** | **Alibaba Sentinel `1.8.5`** + HTTP 429 指数退避 + RocketMQ `5.x`/本地双模事件总线 + XXL-Job `2.4.1` | 保护平台开放接口不触发限流雪崩、OAuth Token 分布式锁自动续期、15 天未妥投预警与每日对账 |
| **供应链与财务** | 移动加权成本引擎 · 体积重(`L×W×H/6000`)计费 · DOS 补货预测 · `(order_no, fee_type)` 联合唯一键 + `BigDecimal` | 防止财务重试重复入账、精准核算多币种单笔毛利、退货退款自动红冲重算、异常运费标红 `DIFF_RED` |
| **AI 智能助手** | **Spring AI `1.1.2`**（OpenAI 兼容接入通义千问等大模型）· **WebFlux SSE** · Redis ChatMemory · 双路混合 RAG | 强制 `platform/site/is_active=1` 过滤（**旧版 v1 政策 0 串味**）、5 个只读 `@Tool` 强制店铺鉴权防越权、160 题离线评测 Top-5 召回率 **100%** |
| **前端工作台** | **Vue 3.5** · TypeScript · **Element-Plus** · **ECharts 5** · Pinia · Vue Router · Vite 6 | 暗夜磨砂旗舰级 UI、分屏登录/注册门户、11 大业务视图、实时 SSE 流式打字机对话、CSV 报表导出 |

---

## 三、项目目录结构

```text
youmai-crossborder-erp/
├── specs/SDD_SPEC.md                     # SDD 需求与全链路规格说明书（V1.0 + V2.0）
├── .env.example                          # 环境变量模板（真实密钥请配置在被 .gitignore 忽略的 .env 中）
├── deploy/
│   ├── docker-compose.yml                # 全量中间件编排（MySQL/Redis/Nacos/RocketMQ/ES/Milvus/MinIO/XXL-Job）
│   └── sql/
│       ├── 01_schema.sql                 # V1.0 核心 21 张数据表
│       ├── 02_seed_data.sql              # V1.0 演示租户/角色/店铺/海外仓/订单/差异单/8篇知识库(含旧版v1)
│       └── 03_v2_enterprise_schema.sql   # V2.0 扩展 7 张企业级数据表（共 28 张）与 V2.0 种子数据
├── scripts/
│   ├── start-local.ps1                   # Windows 零 Docker 极速一键启动脚本
│   └── install-docker-to-e.ps1           # Windows 管理员一键安装 Docker Desktop 至 E:\Docker 脚本
├── backend/                              # Maven 10 模块多模块工程
│   ├── youmai-common                     # JWT 注册登录鉴权、RBAC 权限拦截、Redis RESP2+Lua 锁、Sentinel、AOP 全局审计
│   ├── youmai-mock-sandbox               # Amazon/TikTok/Shopee 开放 API、HTTP 429 与第三方海外仓 WMS 沙箱
│   ├── youmai-channel                    # 三平台策略适配器（HMAC 验签、字段/UTC/币种标准化、OAuth 自动续期）
│   ├── youmai-inventory                  # SKU 二级缓存 + 海外仓 Redis Lua 原子防超卖库存 + 每日 WMS 对账
│   ├── youmai-oms                        # COLA 状态机 + 动态分仓规则热更新 + 尾程轨迹幂等追踪与 Claim 开查
│   ├── youmai-fms                        # 多币种财务对账防重入账 + 跨境售后 RMA 质检上架与财务退款红冲
│   ├── youmai-scm                        # 供应商/采购单(移动加权成本) + 头程海空运体积重清关入库 + 智能补货预测(DOS)
│   ├── youmai-ai                         # 知识库版本治理 + 双路混合 RAG + 5 个只读 @Tool + SSE 编排 + 160 题离线评测
│   └── youmai-bootstrap                  # 启动入口、10 大分组 REST/SSE 控制器与 10 组全链路自动化集成测试
└── frontend/                             # Vue 3 + TypeScript + Element-Plus + ECharts 跨境工作台（11 页面）
```

---

## 四、快速安装与使用说明

### 环境要求
- **JDK**：17 及以上（实测 JDK 17 / 20 均可）
- **Maven**：3.8+
- **Node.js**：18+ / npm 9+
- **MySQL**：8.0+
- **Redis**：3.0+ ~ 7.x（后端已内置 Lettuce `RESP2` 协议兼容，Windows 旧版 Redis 3.0 与 Linux/Docker Redis 7.x 均可直连）

---

### 步骤 1：克隆仓库并初始化数据库（28 张表）

```bash
git clone https://github.com/vanyonggb/youmai-crossborder-erp.git
cd youmai-crossborder-erp
```

在本地 MySQL 8.0 中依次导入 3 个 SQL 脚本（PowerShell / Bash 均可）：

```bash
mysql -u root -p --default-character-set=utf8mb4 < deploy/sql/01_schema.sql
mysql -u root -p --default-character-set=utf8mb4 < deploy/sql/02_seed_data.sql
mysql -u root -p --default-character-set=utf8mb4 < deploy/sql/03_v2_enterprise_schema.sql
```

---

### 步骤 2：配置环境变量与大模型 API Key（安全隔离，严禁提交密钥）

复制根目录的 `.env.example` 为 `.env`（`.env` 已在 `.gitignore` 中忽略）：

```bash
cp .env.example .env
```

按需编辑 `.env`：

```properties
SPRING_PROFILES_ACTIVE=local

# MySQL 与 Redis 连接配置
MYSQL_HOST=127.0.0.1
MYSQL_PORT=3306
MYSQL_DB=youmai_crossborder_erp
MYSQL_USER=root
MYSQL_PASSWORD=你的MySQL密码

REDIS_HOST=127.0.0.1
REDIS_PORT=6379

# 通义千问 DashScope（或 DeepSeek / 智谱 / OpenAI 等任意 OpenAI 兼容接口）
DASHSCOPE_BASE_URL=https://dashscope.aliyuncs.com/compatible-mode
DASHSCOPE_API_KEY=填入你自己的真实API_KEY
DASHSCOPE_CHAT_MODEL=qwen-plus
DASHSCOPE_EMBEDDING_MODEL=text-embedding-v3
```

> **零成本离线演示说明**：如果你暂未配置 `DASHSCOPE_API_KEY` 或账户欠费，系统在首次探测异常后会自动开启 **5 分钟熔断保护**，并无缝降级为**本地双路 RAG 循证流式引擎（`LOCAL_GROUNDED_FALLBACK`）**，SSE 打字机回复、引用溯源、5 个实时 `@Tool` 查库与 160 题评测均可毫秒级正常运行；填入有效 Key 后自动切换为 `QWEN_LIVE` 实时大模型生成。

---

### 步骤 3：启动后端与前端

#### 方式 A：零 Docker 极速本地启动（推荐本机开发与面试演示）

1. 确保本地 MySQL 8.0（3306）与 Redis（6379）已启动。
2. **启动后端（默认端口 `8080`）**：
   ```bash
   cd backend
   mvn package -DskipTests
   java -jar youmai-bootstrap/target/youmai-bootstrap-1.0.0.jar
   ```
3. **启动前端（默认端口 `5173`）**：
   ```bash
   cd frontend
   npm install
   npm run dev
   ```
   *(Windows 用户也可直接执行根目录脚本 `.\scripts\start-local.ps1` 一键拉起。)*

#### 方式 B：Docker Compose 全量中间件模式（`cloud` Profile）

```bash
docker compose -f deploy/docker-compose.yml up -d
# 修改 .env 中 SPRING_PROFILES_ACTIVE=cloud 后启动后端即可接入 Nacos/RocketMQ/XXL-Job
```

---

### 步骤 4：访问工作台与角色权限体验

- **前端登录/注册门户**：http://127.0.0.1:5173/login
- **Knife4j OpenAPI 文档（10 大接口分组）**：http://127.0.0.1:8080/doc.html

#### 预置演示账号（密码均为 `123456`，亦可在 `/register` 自由注册任意角色与店铺组合）

| 用户名 | 角色 | 数据边界（店铺隔离） | 操作权限说明 |
|---|---|---|---|
| `admin` | **超级管理员（ADMIN）** | 全部店铺（101/102/103） | 拥有全站 11 个模块最高权限、AI 知识库版本管理与全局审计 |
| `ops_us` | **跨境运营（OPS）** | 仅美区（`101 Amazon US`, `102 TikTok US`） | 可接单、采购头程、推单与调价；**无法看到新加坡 103 店铺数据，AI 查 103 毛利直接越权拦截**；禁执行财务结算 |
| `ops_sea` | **跨境客服（CS）** | 仅新加坡（`103 Shopee SG`） | 订单与库存只读、可处理授权店铺售后 RMA 与 AI 问答；**禁止推单、调价与财务对账** |
| *(自助注册)* | **跨境财务（FINANCE）** | 注册时自由勾选授权店铺 | 专注多币种财务对账、毛利报表导出与 BI 分析；**禁止推单、取消与改库存** |

---

## 五、核心亮点功能演示路径（面试推荐路线）

1. **登录/注册与 RBAC 隔离（`/login` → `/register`）**：注册一个仅授权 `101, 103` 店铺的 `FINANCE` 账号，进入总览查看实时角色权限矩阵，再到 `/oms` 验证推单按钮自动只读禁用且过滤掉 `102` 店铺。
2. **250 并发 Redis Lua 防超卖压测（`/inventory`）**：点击「执行 250 并发抢 100 件 Lua 防超卖压测」，现场查看 100 精确锁库、150 拦截、**0 超卖、0 重复扣减**与实测 QPS。
3. **上游采购加权成本 → 头程抛重入库 → 智能补货预测（`/scm` & `/replenishment`）**：新建头程空派单实时计算体积重 `L×W×H/6000`，推进一次性报关清关并海外仓签收入库，同步刷新 Redis 库存与在途库存。
4. **售后 RMA 48h 倒计时 + 质检良品上架 + 财务红冲（`/rma` & `/fms`）**：对已发货订单发起 RMA（触发 COLA 状态机 `AFTER_SALE`），执行海外仓良品重上架并审批退款红冲，观察毛利重算变化。
5. **AI 流式助手 + 跨店越权拦截 + 160 题离线评测（`/ai`）**：切换 `ops_us` 点击「越权测试：查 Shopee 新加坡 103 毛利」触发 `DENIED_UNAUTHORIZED` 审计；点击「补货预警 Tool」实时调用 `queryReplenishmentAlerts`；一键运行 160 题离线评测复现 **Top-5 召回 100% / 旧版 v1 0 串味 / 防幻觉拒答 90%**。
6. **ECharts 跨境经营 BI 大屏 & Spring AOP 全局审计（`/bi` & `/audit`）**：查看多平台 GMV/毛利对比、成本结构环形图与 DOS 预警图，导出 CSV 报表并追溯全链路操作日志。

---

## 六、运行全量自动化集成测试（10 组套件）

```bash
cd backend
mvn test
```

10 组自动化测试全面覆盖：渠道验签/幂等/429 退避/OAuth 续期 · SKU 二级缓存一致性 · 250 并发 Redis Lua 零超卖 · COLA 状态机与财务防重对账 · AI 越权拦截与 160 题离线评测 · 用户注册/JWT/RBAC 403 拦截 · 采购移动加权成本与头程抛重入库防重签收 · 补货预测与 AI 补货工具 · RMA 良品上架与退款红冲 · 动态分仓规则/尾程轨迹幂等与 AOP 全局审计。
