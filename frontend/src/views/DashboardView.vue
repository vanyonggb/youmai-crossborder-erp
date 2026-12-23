<template>
  <div>
    <!-- Executive Personalized Welcome Hero -->
    <div class="page-hero">
      <div class="hero-flex">
        <div>
          <div class="hero-eyebrow">
            <span class="eyebrow-pill">{{ userStore.currentUser?.roleName }} ({{ userStore.roleCode }})</span>
            <span class="eyebrow-scope">数据权限边界：{{ userStore.shopScopeText }}</span>
          </div>
          <h1 class="hero-title">欢迎回来，{{ userStore.currentUser?.nickname || '管理员' }}</h1>
          <p class="hero-sub">
            多平台跨境接单 → Redis Lua 海外仓防超卖预占 → COLA 状态机履约 → 多币种毛利对账 → Spring AI 双路 RAG 助手全链路实时在线。
          </p>
        </div>
        <div class="hero-cta">
          <el-button type="primary" size="default" @click="router.push('/ai')">
            <el-icon style="margin-right: 6px"><ChatDotRound /></el-icon>
            体验 AI 流式助手
          </el-button>
          <el-button size="default" class="ghost-btn" @click="router.push('/inventory')">
            250 并发 Lua 压测
          </el-button>
        </div>
      </div>
    </div>

    <!-- 4 Executive KPI Cards -->
    <div class="kpi-grid">
      <div class="kpi-box" @click="router.push('/channel')">
        <div class="kpi-top">
          <span class="kpi-label">授权跨境店铺</span>
          <div class="kpi-icon" style="background: #eef2ff; color: #4f46e5">
            <el-icon :size="18"><Connection /></el-icon>
          </div>
        </div>
        <div class="kpi-val tabular-nums">{{ summary.shopCount ?? '-' }} <span class="kpi-unit">家</span></div>
        <div class="kpi-foot">
          <span>OAuth 告警</span>
          <el-tag :type="(summary.tokenAlertCount || 0) > 0 ? 'danger' : 'success'" size="small" effect="light">
            {{ summary.tokenAlertCount ?? 0 }} 异常
          </el-tag>
        </div>
      </div>

      <div class="kpi-box" @click="router.push('/oms')">
        <div class="kpi-top">
          <span class="kpi-label">授权视角跨境订单</span>
          <div class="kpi-icon" style="background: #e0f2fe; color: #0284c7">
            <el-icon :size="18"><Tickets /></el-icon>
          </div>
        </div>
        <div class="kpi-val tabular-nums">{{ summary.orderCount ?? '-' }} <span class="kpi-unit">单</span></div>
        <div class="kpi-foot">
          <span>待审/待分仓 <b>{{ summary.pendingFulfillmentCount ?? 0 }}</b></span>
          <span>已发货 <b>{{ summary.shippedCount ?? 0 }}</b></span>
        </div>
      </div>

      <div class="kpi-box" @click="router.push('/inventory')">
        <div class="kpi-top">
          <span class="kpi-label">海外仓可用 / 预占</span>
          <div class="kpi-icon" style="background: #fef3c7; color: #d97706">
            <el-icon :size="18"><Box /></el-icon>
          </div>
        </div>
        <div class="kpi-val tabular-nums">
          {{ summary.totalAvailableStock ?? '-' }}
          <span class="kpi-unit" style="color: #d97706">/ {{ summary.totalLockedStock ?? 0 }} 锁</span>
        </div>
        <div class="kpi-foot">
          <span>SKU 缓存命中率</span>
          <b>{{ summary.skuCacheHitRatePct ?? 0 }}%</b>
        </div>
      </div>

      <div class="kpi-box" @click="router.push('/fms')">
        <div class="kpi-top">
          <span class="kpi-label">已核算净毛利 (CNY)</span>
          <div class="kpi-icon" style="background: #dcfce7; color: #059669">
            <el-icon :size="18"><Wallet /></el-icon>
          </div>
        </div>
        <div class="kpi-val tabular-nums" style="color: #059669">
          ¥{{ Number(summary.totalGrossProfitCny || 0).toFixed(2) }}
        </div>
        <div class="kpi-foot">
          <span>标红运费异常单</span>
          <el-tag :type="(summary.diffRedCount || 0) > 0 ? 'danger' : 'success'" size="small" effect="light">
            {{ summary.diffRedCount ?? 0 }} 笔
          </el-tag>
        </div>
      </div>
    </div>

    <!-- 5-Stage Cross-Border Pipeline -->
    <div class="page-card">
      <div class="section-head">
        <div>
          <div class="page-title">跨境出口全链路履约引擎</div>
          <div class="page-subtitle">点击任意节点即可进入对应模块交互演示</div>
        </div>
        <el-tag type="info" effect="plain" size="small">生效知识库 {{ summary.activeKbDocs ?? 0 }} 篇</el-tag>
      </div>
      <div class="pipeline">
        <div v-for="(st, i) in pipelineSteps" :key="st.title" class="pipe-node" @click="router.push(st.to)">
          <div class="pipe-num">0{{ i + 1 }}</div>
          <div class="pipe-title">{{ st.title }}</div>
          <div class="pipe-tech">{{ st.tech }}</div>
        </div>
      </div>
    </div>

    <!-- Role RBAC Matrix + Architecture Spec -->
    <el-row :gutter="18">
      <el-col :xs="24" :lg="13">
        <div class="page-card" style="height: 100%">
          <div class="section-head">
            <div>
              <div class="page-title">当前角色权限矩阵（RBAC + 店铺级数据隔离）</div>
              <div class="page-subtitle">
                您当前以 <b>{{ userStore.currentUser?.roleName }}</b> 身份登录，前后端均同步执行严格权限校验
              </div>
            </div>
            <el-button size="small" type="primary" plain @click="switchToRegister">注册对比其他角色</el-button>
          </div>
          <div class="perm-grid">
            <div v-for="p in permChecklist" :key="p.code" :class="['perm-item', userStore.hasPermission(p.code) ? 'allow' : 'deny']">
              <span class="perm-icon">{{ userStore.hasPermission(p.code) ? '✓' : '🔒' }}</span>
              <div>
                <div class="perm-name">{{ p.label }}</div>
                <div class="perm-desc">{{ userStore.hasPermission(p.code) ? p.allowDesc : '当前角色只读/无操作权限（后端403拦截）' }}</div>
              </div>
            </div>
          </div>
        </div>
      </el-col>

      <el-col :xs="24" :lg="11">
        <div class="page-card" style="height: 100%">
          <div class="page-title" style="margin-bottom: 12px">企业级核心技术底座</div>
          <div class="spec-list">
            <div class="spec-row">
              <span class="spec-k">订单状态机</span>
              <span class="spec-v">Alibaba COLA StateMachine 4.3 + DB CAS 乐观锁</span>
            </div>
            <div class="spec-row">
              <span class="spec-k">防超卖内核</span>
              <span class="spec-v">Redis Lua 原子脚本 + orderNo+skuId 幂等防重扣</span>
            </div>
            <div class="spec-row">
              <span class="spec-k">平台抗限流</span>
              <span class="spec-v">Alibaba Sentinel 令牌桶 + HTTP 429 指数退避自愈</span>
            </div>
            <div class="spec-row">
              <span class="spec-k">财务防重入</span>
              <span class="spec-v">(order_no, fee_type) 联合唯一键 + BigDecimal 核算</span>
            </div>
            <div class="spec-row">
              <span class="spec-k">AI 混合智能</span>
              <span class="spec-v">Spring AI 1.1 + WebFlux SSE + 双路 RAG + 只读 @Tool</span>
            </div>
          </div>
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import http from '../api/http'
import { useUserStore } from '../stores/userStore'

const router = useRouter()
const userStore = useUserStore()
const summary = ref<Record<string, any>>({})

const pipelineSteps = [
  { title: '多平台接单', tech: 'HMAC 验签 · 字段/UTC 标准化', to: '/channel' },
  { title: '共享仓锁库', tech: 'Redis Lua 原子预占 · 0 超卖', to: '/inventory' },
  { title: 'COLA 履约推单', tech: '分仓规则 · PO BOX 审单', to: '/oms' },
  { title: '财务日终对账', tech: '多币种 BigDecimal · DIFF_RED', to: '/fms' },
  { title: 'AI 业务助手', tech: '双路 RAG · 只读 @Tool 鉴权', to: '/ai' }
]

const permChecklist = [
  { code: 'channel:manage', label: '多平台接单与 Token 续期', allowDesc: '可模拟 Webhook 接单与刷新 OAuth 授权' },
  { code: 'inventory:write', label: 'SKU 调价与库存写操作', allowDesc: '可调价触发先写库再删 Redis 缓存' },
  { code: 'oms:fulfill', label: '海外仓推单与取消释锁', allowDesc: '可推动 COLA 状态机与回传尾程运单号' },
  { code: 'fms:reconcile', label: '多币种每日财务对账', allowDesc: '可拉取平台与海外仓账单重算单笔毛利' },
  { code: 'ai:kb:manage', label: 'AI 知识库版本治理', allowDesc: '可上传新版本政策并自动失效旧版切片' },
  { code: 'ai:chat', label: 'AI 流式问答与实时查数', allowDesc: '自动按当前授权店铺边界拦截跨店越权' }
]

function switchToRegister() {
  userStore.logout()
  router.push('/register')
}

onMounted(async () => {
  summary.value = await http.get('/dashboard/summary')
})
</script>

<style scoped>
.hero-flex {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 20px;
  flex-wrap: wrap;
  position: relative;
  z-index: 2;
}
.hero-eyebrow {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
  margin-bottom: 10px;
}
.eyebrow-pill {
  background: rgba(99, 102, 241, 0.32);
  border: 1px solid rgba(129, 140, 248, 0.5);
  color: #e0e7ff;
  font-size: 11.5px;
  font-weight: 700;
  padding: 3px 10px;
  border-radius: 99px;
}
.eyebrow-scope {
  font-size: 12px;
  color: #94a3b8;
}
.hero-title {
  margin: 0 0 6px;
  font-size: 23px;
  font-weight: 800;
  letter-spacing: -0.02em;
}
.hero-sub {
  margin: 0;
  font-size: 13px;
  color: #cbd5e1;
  max-width: 660px;
  line-height: 1.6;
}
.hero-cta {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}
.ghost-btn {
  background: rgba(255, 255, 255, 0.08);
  border: 1px solid rgba(255, 255, 255, 0.22);
  color: #f8fafc;
}
.ghost-btn:hover {
  background: rgba(255, 255, 255, 0.16);
  color: #ffffff;
}

.kpi-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 16px;
  margin-bottom: 18px;
}
.kpi-box {
  background: #ffffff;
  border: 1px solid rgba(15, 23, 42, 0.07);
  border-radius: 14px;
  padding: 18px 20px;
  cursor: pointer;
  transition: all 0.2s ease;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.03), 0 8px 24px -16px rgba(15, 23, 42, 0.12);
}
.kpi-box:hover {
  transform: translateY(-2px);
  border-color: rgba(79, 70, 229, 0.25);
  box-shadow: 0 14px 28px -18px rgba(79, 70, 229, 0.35);
}
.kpi-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
}
.kpi-label {
  font-size: 13px;
  font-weight: 600;
  color: #64748b;
}
.kpi-icon {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.kpi-val {
  font-size: 28px;
  font-weight: 800;
  color: #0f172a;
  margin: 10px 0 8px;
  letter-spacing: -0.02em;
}
.kpi-unit {
  font-size: 13px;
  font-weight: 600;
  color: #64748b;
}
.kpi-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 12px;
  color: #64748b;
}

.section-head {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  flex-wrap: wrap;
  margin-bottom: 14px;
}

.pipeline {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
  gap: 12px;
}
.pipe-node {
  background: linear-gradient(180deg, #f8fafc 0%, #ffffff 100%);
  border: 1px solid rgba(15, 23, 42, 0.08);
  border-radius: 12px;
  padding: 14px 15px;
  cursor: pointer;
  transition: all 0.18s ease;
}
.pipe-node:hover {
  border-color: #4f46e5;
  background: #eef2ff;
  transform: translateY(-2px);
}
.pipe-num {
  font-size: 11px;
  font-weight: 800;
  color: #4f46e5;
  margin-bottom: 4px;
}
.pipe-title {
  font-size: 14px;
  font-weight: 700;
  color: #0f172a;
  margin-bottom: 4px;
}
.pipe-tech {
  font-size: 11.5px;
  color: #64748b;
}

.perm-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 10px;
}
.perm-item {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 11px 12px;
  border-radius: 10px;
  border: 1px solid transparent;
}
.perm-item.allow {
  background: #f0fdf4;
  border-color: #bbf7d0;
}
.perm-item.deny {
  background: #fff1f2;
  border-color: #fecdd3;
}
.perm-icon {
  font-size: 13px;
  font-weight: 800;
  margin-top: 1px;
}
.perm-name {
  font-size: 12.5px;
  font-weight: 700;
  color: #0f172a;
}
.perm-desc {
  font-size: 11px;
  color: #64748b;
  margin-top: 2px;
  line-height: 1.4;
}

.spec-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
.spec-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  padding: 10px 12px;
  border-radius: 10px;
  background: #f8fafc;
  border: 1px solid rgba(15, 23, 42, 0.05);
}
.spec-k {
  font-size: 12px;
  font-weight: 700;
  color: #4f46e5;
  white-space: nowrap;
}
.spec-v {
  font-size: 12px;
  color: #334155;
  text-align: right;
}
</style>
