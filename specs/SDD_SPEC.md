# 《优脉云跨境 ERP》SDD 需求分析与完整技术方案设计

> 本方案严格遵循 **SDD（Spec-Driven Development，规范驱动开发）** 范式制定，并与《优脉云跨境 ERP》轻量版逐字稿及 4 页版简历实现 **100% 业务域、技术栈、表结构与量化指标对齐**。所有基础设施与通用中后台能力优先复用 GitHub 成熟高星开源轮子，仅聚焦自研 5 大跨境核心业务模块。

---

## 第一部分：SDD 需求规格分析（Requirements Specification）

### 1.1 业务背景与目标客群
- **目标用户**：面向小微跨境出口商户（典型试点体量：3~5 家合作商户、合计 10~15 个跨境店铺、20~30 名运营/客服/老板用户、数千级 SKU、日常 300~800 单/天、大促峰值 3000~5000 单/天）。
- **核心解决痛点**：
  1. **多店切换繁琐**：Amazon、TikTok Shop、Shopee 字段/时区/币种各异，手工导单效率低且 OAuth 授权易过期漏单；
  2. **共享库存易超卖**：多平台共用 1~2 家第三方海外仓库存，爆单并发扣减易超卖引发平台绩效扣分；
  3. **履约状态易错乱**：取消单与海外仓出库并发到达时易错发，多条件搜单慢；
  4. **手工算账易漏错**：平台佣金与海外仓运费分散，网络超时重试易重复记账导致毛利失真；
  5. **查规则与查数慢**：跨站点政策易混淆、大模型易产生幻觉，且查实时订单/库存/毛利需严格隔离店铺权限。

### 1.2 角色与系统边界
| 角色 / 外部系统 | 核心职责与系统边界 |
| :--- | :--- |
| **商户管理员（老板）** | 租户内店铺 OAuth 授权绑定、海外仓配置、分仓规则配置、全店毛利与异常对账总览、AI 经营问数 |
| **跨境运营人员** | 仅可访问**本人被授权店铺**的 SKU 档案、海外仓库存镜像、异常审单、AI 政策问答与授权店铺查数 |
| **跨境客服人员** | 多条件快速检索订单与运单状态、超时未签收跟进、AI 售后 SOP 问答与转人工衔接 |
| **外部跨境电商平台** | Amazon（SP-API）/ TikTok Shop / Shopee Open API：**研发期提供内置标准 Mock 开放平台沙箱**（完整模拟 OAuth 2.0 授权续期、签名校验、Webhook 实时推单、增量拉单、429 频控响应、发货运单回传） |
| **第三方海外仓服务商** | 实物拣货与出库由海外仓负责；ERP 通过 **标准 HTTP API（内置海外仓 Mock 沙箱）** 同步库存镜像、下发出库指令、接收运单号及拉取运费账单 |

### 1.3 核心功能需求与 EARS 验收标准

1. **AI 跨境业务智能助手（`youmai-ai`）**：
   - **知识入库与防旧条款串味**：文档原件存 MinIO，按 500 字/块（50 字重叠）切分，通义千问 Embedding 写入 Milvus 并同步 ES 切片索引，打标 `platform`、`site`、`doc_type`、`is_active`；更新文档时自动将旧版本置为 `is_active = false`。
   - **双路召回 + Rerank + 强引用防幻觉**：结合 Redis `ChatMemory`（最近 10 轮）理解指代，执行 `ES BM25 + Milvus 向量` 双路召回（强制过滤 `platform`、`site`、`is_active = true`），Rerank 重排取 Top-5 注入 Prompt 并输出引用来源；无命中或低置信度时自动拒答并提示转人工。
   - **安全只读 Tool Calling**：封装订单物流、海外仓库存、店铺毛利、对账异常 4 个只读 `@Tool`，执行前校验 `tenant_id` 与授权 `shop_ids`（防越权），配 Sentinel 限流熔断与 `ai_tool_call_log` 审计日志；WebFlux SSE 流式推送首字 `< 1s`。
2. **多平台店铺接入与订单同步（`youmai-channel`）**：
   - 策略 + 适配器模式统一收口 Amazon / TikTok Shop / Shopee 验签、UTC 时区与币种标准化，基于 `(platform, platform_order_id)` 幂等入单；
   - 外呼走 RocketMQ 队列削峰 + Sentinel 限流 + 退避重试防 429；XXL-Job 配合分布式锁自动续期 OAuth `access_token` 并告警异常店铺；Webhook 实时优先 + 定时增量轮询兜底。
3. **商品档案与海外仓共享库存（`youmai-mdm-inventory`）**：
   - `Redis + MySQL` 二级缓存（Redisson 锁防击穿 + 随机 TTL 防雪崩 + 先更库再删缓存）；
   - 多渠道下单执行 **Redis Lua 原子预占** + RocketMQ 异步落库写 `inv_stock_flow`（幂等唯一键），超时/取消经延迟消息释放；XXL-Job 每日与海外仓 HTTP API 对账抹平差异。
4. **订单状态机与海外仓履约（`youmai-oms`）**：
   - RocketMQ 事务消息保建单与锁库一致；`cola-component-statemachine` + `WHERE order_status = #{oldStatus}` 防并发错发并记 `oms_order_status_log`；
   - 按目的国与可用库存规则自动分仓（异常单挂起人工审单），HTTP 推单海外仓并回传运单号；订单异步同步 ES 支撑 `< 200ms` 多条件搜索。
5. **轻量级跨境账单对账与毛利统计（`youmai-fms`）**：
   - XXL-Job 每日拉取平台佣金与海外仓运费账单，以 `(order_no, fee_type)` 联合唯一索引 + Redisson 分布式锁严防超时重试重复入账，`BigDecimal` 按参考汇率核算单笔与店铺毛利并标红差异。

---

## 第二部分：GitHub 开源框架与模块复用清单（不重复造轮子）

- **中后台与前端底座**：`YunaiV/yudao-cloud` / `YunaiV/ruoyi-vue-pro` + `yudao-ui-admin-vue3`（MIT，直接复用 RBAC 权限、SaaS 多租户 `tenant_id`、JWT 鉴权、字典、文件抽象及 Vue 3 + Element-Plus 动态路由后台壳子）
- **微服务治理与限流**：`alibaba/spring-cloud-alibaba`（Nacos / Gateway / OpenFeign）+ `alibaba/Sentinel`
- **轻量状态机组件**：`alibaba/COLA` → `cola-component-statemachine`（Apache-2.0，流式 DSL 统一管控订单状态流转）
- **AI 与大模型生态**：`spring-ai` + `alibaba/spring-ai-alibaba`（DashScope 通义千问 Chat / Embedding / Rerank + `MilvusVectorStore` + `@Tool` + WebFlux SSE）
- **分布式锁与原子 Lua**：`redisson/redisson`
- **ORM / 对象存储 / 接口文档**：`baomidou/mybatis-plus` + `minio/minio-java` + `xiaoymin/knife4j` + `dromara/hutool`

---

## 第三部分：双模式运行工程设计（兼顾标准微服务代码与本机免 Docker 一键启动）

- **`cloud` 标准微服务模式**：完整提供 Nacos、Gateway、RocketMQ（事务/延迟消息）、Elasticsearch、Milvus、MinIO、XXL-Job 生产级代码实现与一键 `docker-compose.yml`，代码结构与简历/逐字稿 100% 严丝合缝。
- **`local` 本机轻量直跑模式**：适配你当前未装 Docker、但已有 `MySQL 8.0` 与 `D:\Redis` 的 Windows 本机环境，通过 Profile 接口桥接实现本机零 Docker 一键启动前后端、跑通全流程页面演示、250 并发 Lua 防超卖压测与 160 条 AI 离线评测集跑分。

---

## 第四部分：15 张核心数据库表与分阶段实施计划

详见对话面板中的交互式 SDD 设计蓝图（Phase 1 底座建表 → Phase 2 渠道适配与 Mock 沙箱 → Phase 3 二级缓存与 Lua 防超卖压测 → Phase 4 COLA 状态机、分仓履约与唯一键对账 → Phase 5 Spring AI 双路 RAG/Tool Calling/160 条评测集 → Phase 6 Vue3 工作台全栈联调）。


---

## V2.0 企业级全链路扩展规格（Phase 7 ~ 10）

### 1. 供应链采购与头程入库中心（`youmai-scm`）
- **供应商与采购单（PO）**：`DRAFT -> APPROVED -> RECEIVED`，国内采购收货时自动按移动加权平均法更新 SKU 采购成本并清理 Redis 二级缓存。
- **头程物流备货单**：支持海运（`SEA`）/空运（`AIR`）、箱规实重 vs 体积重（`L*W*H/6000*箱数`）取大计费、HS 编码与一次性头程清关追踪（`PACKING -> CUSTOMS_CLEARANCE -> IN_TRANSIT -> RECEIVED`）。
- **签收入库原子联动**：分布式锁防重签收，将 `in_transit_stock` 转为海外仓可用库存并同步预热 Redis，写 `INBOUND` 流水，分摊单件头程运费。

### 2. 智能补货预测与断货预警引擎
- 结合可用库存 + 头程在途库存 + 加权日均销量（ADS）+ 工厂交付周期 + 海空运头程时效，实时计算可售天数（DOS）与风险等级（`RED_AIR` / `YELLOW_SEA` / `GREEN` / `OVERSTOCK`），支持一键转采购单与 AI `@Tool` 实时查询。

### 3. 跨境售后退货与海外仓质检中心（RMA）
- 闭环 COLA 状态机 `SHIPPED -> AFTER_SALE`，内置 Amazon 48 小时响应倒计时；海外仓质检判定良品（`GOOD`）原子回增海外仓可用库存与 Redis（`RMA_RESTOCK`），残次品（`DEFECTIVE`）入残次仓不回流可售；审批退款后向 `fms_fee_detail` 写入负向 `REFUND` 红冲记录并自动重算单笔净毛利。

### 4. 动态分仓规则可视化 & 尾程轨迹幂等追踪
- 支持在线增删改 `oms_warehouse_rule` 并热刷新 Redis 只读缓存；按 `(tracking_no, node_code)` 幂等落库 USPS/UPS/NinjaVan 尾程轨迹，支持 15 天未妥投异常单发起海外仓丢件开查（`CLAIM_OPEN`）。

### 5. ECharts 跨境 BI 经营大屏、报表导出与 AOP 全局审计中心
- 多平台 GMV/净毛利对比、成本结构拆解环形图、海外仓 DOS 预警柱状图；授权范围 CSV 导出（毛利对账表、补货建议表）；Spring AOP `@AuditAction` 全局记录敏感操作至 `sys_audit_log`。
