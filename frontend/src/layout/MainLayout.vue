<template>
  <el-container class="layout-root">
    <!-- Luxury Dark Obsidian Sidebar -->
    <el-aside width="244px" class="sidebar">
      <div class="brand">
        <div class="brand-logo">
          <svg viewBox="0 0 36 36" fill="none" xmlns="http://www.w3.org/2000/svg" width="32" height="32">
            <rect width="36" height="36" rx="10" fill="url(#sbGrad)" />
            <path d="M9 12L14.5 22L18 15.5L21.5 22L27 12" stroke="white" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round" />
            <circle cx="18" cy="25.5" r="2" fill="#38bdf8" />
            <defs>
              <linearGradient id="sbGrad" x1="0" y1="0" x2="36" y2="36" gradientUnits="userSpaceOnUse">
                <stop stop-color="#4f46e5" />
                <stop offset="1" stop-color="#0ea5e9" />
              </linearGradient>
            </defs>
          </svg>
        </div>
        <div>
          <div class="brand-name">优脉云跨境 ERP</div>
          <div class="brand-sub">CROSS-BORDER PRO</div>
        </div>
      </div>

      <div class="nav-scroll">
        <div class="nav-group-label">经营决策中心</div>
        <el-menu
          :default-active="route.path"
          router
          background-color="transparent"
          text-color="#94a3b8"
          active-text-color="#ffffff"
          class="side-menu"
        >
          <el-menu-item index="/">
            <el-icon><DataAnalysis /></el-icon>
            <span>跨境经营总览</span>
          </el-menu-item>
          <el-menu-item index="/bi">
            <el-icon><TrendCharts /></el-icon>
            <span>BI 经营分析大屏</span>
            <span class="ai-pill">BI</span>
          </el-menu-item>

          <div class="nav-group-label">上游供应链 & 补货</div>
          <el-menu-item index="/scm">
            <el-icon><Ship /></el-icon>
            <span>采购与头程入库</span>
          </el-menu-item>
          <el-menu-item index="/replenishment">
            <el-icon><AlarmClock /></el-icon>
            <span>智能补货预测</span>
            <span class="warn-pill">DOS</span>
          </el-menu-item>

          <div class="nav-group-label">跨境履约 & 财务中台</div>
          <el-menu-item index="/channel">
            <el-icon><Connection /></el-icon>
            <span>多平台渠道与授权</span>
          </el-menu-item>
          <el-menu-item index="/inventory">
            <el-icon><Box /></el-icon>
            <span>海外仓共享库存</span>
          </el-menu-item>
          <el-menu-item index="/oms">
            <el-icon><Tickets /></el-icon>
            <span>跨境订单与履约</span>
          </el-menu-item>
          <el-menu-item index="/rma">
            <el-icon><RefreshLeft /></el-icon>
            <span>跨境售后退货 RMA</span>
          </el-menu-item>
          <el-menu-item index="/fms">
            <el-icon><Wallet /></el-icon>
            <span>多币种财务对账</span>
            <span v-if="!userStore.hasPermission('fms:view')" class="lock-pill">受限</span>
          </el-menu-item>

          <div class="nav-group-label">AI 智能与合规治理</div>
          <el-menu-item index="/ai">
            <el-icon><ChatDotRound /></el-icon>
            <span>AI 跨境业务助手</span>
            <span class="ai-pill">RAG</span>
          </el-menu-item>
          <el-menu-item index="/audit">
            <el-icon><DocumentChecked /></el-icon>
            <span>全局操作审计</span>
          </el-menu-item>
        </el-menu>
      </div>

      <!-- Current User & Role Identity Card -->
      <div class="user-card" v-if="userStore.currentUser">
        <div class="uc-row">
          <div class="uc-avatar" :style="{ background: roleAccent(userStore.roleCode) }">
            {{ (userStore.currentUser.nickname || 'U').slice(0, 1) }}
          </div>
          <div class="uc-info">
            <div class="uc-name">{{ userStore.currentUser.nickname }}</div>
            <div class="uc-role">
              <span class="role-dot" :style="{ background: roleAccent(userStore.roleCode) }"></span>
              {{ userStore.currentUser.roleName }} · {{ userStore.roleCode }}
            </div>
          </div>
        </div>
        <div class="uc-scope">
          <span>数据域：{{ userStore.shopScopeText }}</span>
        </div>
        <div class="uc-actions">
          <button class="uc-btn" @click="goRegisterNew">注册新角色</button>
          <button class="uc-btn danger" @click="handleLogout">退出登录</button>
        </div>
      </div>
    </el-aside>

    <!-- Main Workspace -->
    <el-container class="right-shell">
      <el-header class="topbar">
        <div class="topbar-left">
          <div class="page-crumb">
            <span class="crumb-title">{{ route.meta?.title || '跨境经营总览' }}</span>
            <span class="live-chip">
              <span class="live-dot"></span>
              本地模式 · MySQL + Redis
            </span>
          </div>
        </div>

        <div class="topbar-right">
          <el-tag :color="roleBg(userStore.roleCode)" class="role-badge-pill" effect="plain">
            {{ userStore.currentUser?.roleName }} · {{ userStore.shopScopeText }}
          </el-tag>

          <el-dropdown trigger="click" @command="handleQuickSwitch">
            <el-button size="small" class="switch-btn">
              <el-icon style="margin-right: 4px"><Switch /></el-icon>
              切换演示角色
            </el-button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item command="admin">王老板 · ADMIN（全店全权）</el-dropdown-item>
                <el-dropdown-item command="ops_us">张运营 · OPS（仅美区 101,102）</el-dropdown-item>
                <el-dropdown-item command="ops_sea">陈客服 · CS（仅新加坡 103）</el-dropdown-item>
                <el-dropdown-item divided command="__REGISTER__">＋ 注册自定义角色账号</el-dropdown-item>
                <el-dropdown-item command="__LOGOUT__">退出返回登录页</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>

          <el-link href="http://127.0.0.1:8080/doc.html" target="_blank" type="primary" style="font-size: 12.5px; white-space: nowrap">
            Knife4j API
          </el-link>
        </div>
      </el-header>

      <el-main class="main-body">
        <router-view :key="userStore.switchVersion" />
      </el-main>
    </el-container>
  </el-container>
</template>

<script setup lang="ts">
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '../stores/userStore'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

function roleAccent(role: string) {
  if (role === 'ADMIN') return 'linear-gradient(135deg, #6366f1, #8b5cf6)'
  if (role === 'OPS') return 'linear-gradient(135deg, #0ea5e9, #2563eb)'
  if (role === 'FINANCE') return 'linear-gradient(135deg, #f59e0b, #ea580c)'
  return 'linear-gradient(135deg, #10b981, #059669)'
}

function roleBg(role: string) {
  if (role === 'ADMIN') return '#eef2ff'
  if (role === 'OPS') return '#e0f2fe'
  if (role === 'FINANCE') return '#fef3c7'
  return '#dcfce7'
}

function handleLogout() {
  userStore.logout()
  ElMessage.info('已安全退出登录')
  router.push('/login')
}

function goRegisterNew() {
  userStore.logout()
  router.push('/register')
}

async function handleQuickSwitch(cmd: string) {
  if (cmd === '__LOGOUT__') {
    handleLogout()
    return
  }
  if (cmd === '__REGISTER__') {
    goRegisterNew()
    return
  }
  const user = await userStore.quickSwitchDemoUser(cmd)
  ElMessage.success(`已重新签发 JWT 并切换至 ${user.nickname}（${user.roleName}）`)
}
</script>

<style scoped>
.layout-root {
  height: 100vh;
  overflow: hidden;
}

.sidebar {
  background: linear-gradient(180deg, #070c18 0%, #0d1526 60%, #0b1120 100%);
  color: #f8fafc;
  display: flex;
  flex-direction: column;
  border-right: 1px solid rgba(148, 163, 184, 0.12);
}

.brand {
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 20px 18px 16px;
  border-bottom: 1px solid rgba(148, 163, 184, 0.1);
}
.brand-name {
  font-size: 15.5px;
  font-weight: 800;
  color: #f8fafc;
  letter-spacing: 0.2px;
}
.brand-sub {
  font-size: 10px;
  letter-spacing: 1.4px;
  color: #64748b;
  margin-top: 2px;
}

.nav-scroll {
  flex: 1;
  overflow-y: auto;
  padding: 10px 10px;
}

.nav-group-label {
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 0.8px;
  color: #475569;
  padding: 12px 12px 6px;
  text-transform: uppercase;
}

.side-menu {
  border-right: none;
}

:deep(.el-menu-item) {
  height: 42px;
  line-height: 42px;
  border-radius: 10px;
  margin-bottom: 3px;
  font-size: 13.5px;
  font-weight: 500;
  transition: all 0.18s ease;
}

:deep(.el-menu-item:hover) {
  background: rgba(255, 255, 255, 0.06) !important;
  color: #f8fafc !important;
}

:deep(.el-menu-item.is-active) {
  background: linear-gradient(90deg, rgba(79, 70, 229, 0.88), rgba(14, 165, 233, 0.72)) !important;
  color: #ffffff !important;
  font-weight: 600;
  box-shadow: 0 6px 18px -6px rgba(79, 70, 229, 0.75);
}

.ai-pill {
  margin-left: auto;
  font-size: 10px;
  font-weight: 700;
  padding: 1px 6px;
  border-radius: 99px;
  background: rgba(56, 189, 248, 0.2);
  color: #7dd3fc;
}
.warn-pill {
  margin-left: auto;
  font-size: 10px;
  font-weight: 700;
  padding: 1px 6px;
  border-radius: 99px;
  background: rgba(245, 158, 11, 0.22);
  color: #fcd34d;
}

.lock-pill {
  margin-left: auto;
  font-size: 10px;
  padding: 1px 6px;
  border-radius: 99px;
  background: rgba(244, 63, 94, 0.22);
  color: #fda4af;
}

.user-card {
  margin: 10px 12px 14px;
  padding: 12px 12px;
  border-radius: 13px;
  background: rgba(255, 255, 255, 0.045);
  border: 1px solid rgba(148, 163, 184, 0.14);
}
.uc-row {
  display: flex;
  align-items: center;
  gap: 10px;
}
.uc-avatar {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 800;
  font-size: 14px;
  color: #ffffff;
  flex-shrink: 0;
}
.uc-info {
  min-width: 0;
}
.uc-name {
  font-size: 13px;
  font-weight: 700;
  color: #f8fafc;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.uc-role {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 11px;
  color: #94a3b8;
  margin-top: 2px;
}
.role-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
}
.uc-scope {
  margin-top: 8px;
  padding: 5px 8px;
  border-radius: 7px;
  background: rgba(15, 23, 42, 0.7);
  font-size: 11px;
  color: #cbd5e1;
}
.uc-actions {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 6px;
  margin-top: 9px;
}
.uc-btn {
  border: 1px solid rgba(148, 163, 184, 0.22);
  background: rgba(255, 255, 255, 0.04);
  color: #cbd5e1;
  font-size: 11.5px;
  padding: 5px 0;
  border-radius: 7px;
  cursor: pointer;
  transition: all 0.16s ease;
}
.uc-btn:hover {
  background: rgba(255, 255, 255, 0.12);
  color: #ffffff;
}
.uc-btn.danger:hover {
  background: rgba(244, 63, 94, 0.2);
  border-color: rgba(244, 63, 94, 0.45);
  color: #fecdd3;
}

.right-shell {
  background: radial-gradient(circle at 80% 0%, rgba(99, 102, 241, 0.06) 0%, transparent 45%), #f1f5f9;
}

.topbar {
  background: rgba(255, 255, 255, 0.86);
  backdrop-filter: blur(14px);
  border-bottom: 1px solid rgba(15, 23, 42, 0.07);
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: nowrap;
  gap: 10px;
  padding: 0 20px;
  height: 58px !important;
}

.page-crumb {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}
.crumb-title {
  font-size: 15.5px;
  font-weight: 800;
  color: #0f172a;
  letter-spacing: -0.01em;
  white-space: nowrap;
}
.live-chip {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11px;
  font-weight: 600;
  color: #047857;
  background: #ecfdf5;
  border: 1px solid #a7f3d0;
  padding: 2px 9px;
  border-radius: 99px;
  white-space: nowrap;
}
.live-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #10b981;
}

.topbar-right {
  display: flex;
  align-items: center;
  flex-wrap: nowrap;
  gap: 8px;
  flex-shrink: 0;
}
.role-badge-pill {
  border-color: rgba(79, 70, 229, 0.22);
  color: #312e81;
  font-weight: 600;
}
@media (max-width: 1220px) {
  .role-badge-pill {
    display: none;
  }
}
.switch-btn {
  border-radius: 8px;
}

.main-body {
  padding: 20px 22px 28px;
  overflow-y: auto;
}
</style>
