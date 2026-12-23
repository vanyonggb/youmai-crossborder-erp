<template>
  <div class="auth-shell">
    <!-- Left Hero: Global Cross-Border Telemetry Canvas -->
    <div class="auth-hero">
      <div class="ambient-orb orb-1"></div>
      <div class="ambient-orb orb-2"></div>

      <div class="hero-content">
        <div class="hero-brand">
          <div class="logo-mark">
            <svg viewBox="0 0 36 36" fill="none" xmlns="http://www.w3.org/2000/svg" width="32" height="32">
              <rect width="36" height="36" rx="10" fill="url(#ymGrad)" />
              <path d="M9 12L14.5 22L18 15.5L21.5 22L27 12" stroke="white" stroke-width="2.6" stroke-linecap="round" stroke-linejoin="round" />
              <circle cx="18" cy="25.5" r="2" fill="#38bdf8" />
              <defs>
                <linearGradient id="ymGrad" x1="0" y1="0" x2="36" y2="36" gradientUnits="userSpaceOnUse">
                  <stop stop-color="#4f46e5" />
                  <stop offset="1" stop-color="#0ea5e9" />
                </linearGradient>
              </defs>
            </svg>
          </div>
          <div>
            <div class="brand-title">优脉云跨境 ERP</div>
            <div class="brand-sub">YOUMAI CROSS-BORDER INTELLIGENCE</div>
          </div>
        </div>

        <h1 class="hero-headline">
          多平台出海履约<br />
          <span class="gradient-text">与 AI 经营协同中枢</span>
        </h1>
        <p class="hero-desc">
          专为中小跨境出口企业打造的一体化自研 ERP：统一接入 Amazon、TikTok Shop 与 Shopee，
          以 Redis Lua 守住海外仓零超卖底线，以 COLA 状态机管控全链路履约，以 Spring AI 双路 RAG 守护店铺合规。
        </p>

        <!-- Stylized Global Fulfillment Route SVG Map -->
        <div class="route-card">
          <div class="route-header">
            <span class="live-dot"></span>
            <span>实时跨境供应链链路 · 深圳总部 → 美西 / 新加坡海外仓</span>
          </div>
          <svg viewBox="0 0 460 120" class="route-svg">
            <defs>
              <linearGradient id="arcUS" x1="0%" y1="0%" x2="100%" y2="0%">
                <stop offset="0%" stop-color="#6366f1" />
                <stop offset="100%" stop-color="#38bdf8" />
              </linearGradient>
              <linearGradient id="arcSG" x1="0%" y1="0%" x2="100%" y2="0%">
                <stop offset="0%" stop-color="#6366f1" />
                <stop offset="100%" stop-color="#10b981" />
              </linearGradient>
            </defs>
            <!-- Grid subtle lines -->
            <line x1="20" y1="95" x2="440" y2="95" stroke="rgba(148,163,184,0.14)" stroke-dasharray="3 5" />
            <!-- Arc to US_WEST -->
            <path d="M 80 78 Q 220 8 380 42" fill="none" stroke="url(#arcUS)" stroke-width="2.2" stroke-dasharray="6 5" class="dash-anim" />
            <!-- Arc to SEA_SG -->
            <path d="M 80 78 Q 165 108 260 88" fill="none" stroke="url(#arcSG)" stroke-width="2.2" stroke-dasharray="5 4" class="dash-anim" />

            <!-- Origin: Shenzhen -->
            <circle cx="80" cy="78" r="6" fill="#6366f1" />
            <circle cx="80" cy="78" r="12" fill="rgba(99,102,241,0.25)" />
            <text x="80" y="106" text-anchor="middle" fill="#e2e8f0" font-size="11" font-weight="600">深圳总部 ERP</text>

            <!-- Node: SEA_SG -->
            <circle cx="260" cy="88" r="5.5" fill="#10b981" />
            <circle cx="260" cy="88" r="11" fill="rgba(16,185,129,0.25)" />
            <text x="260" y="112" text-anchor="middle" fill="#a7f3d0" font-size="11">新加坡樟宜仓 SEA_SG</text>

            <!-- Node: US_WEST -->
            <circle cx="380" cy="42" r="6" fill="#38bdf8" />
            <circle cx="380" cy="42" r="13" fill="rgba(56,189,248,0.25)" />
            <text x="380" y="68" text-anchor="middle" fill="#bae6fd" font-size="11" font-weight="600">美西洛杉矶仓 US_WEST</text>
          </svg>
        </div>

        <!-- Floating Metrics Strip -->
        <div class="hero-metrics">
          <div class="metric-pill">
            <div class="metric-num tabular-nums">796 QPS</div>
            <div class="metric-lbl">Redis Lua 零超卖预占</div>
          </div>
          <div class="metric-pill">
            <div class="metric-num tabular-nums">100%</div>
            <div class="metric-lbl">RAG 域内 Top-5 召回</div>
          </div>
          <div class="metric-pill">
            <div class="metric-num tabular-nums">0 串味</div>
            <div class="metric-lbl">旧版政策版本自动隔离</div>
          </div>
        </div>
      </div>

      <div class="hero-footer">
        Spring Boot 3.5 · Spring AI 1.1 · COLA StateMachine · RBAC 店铺级权限隔离
      </div>
    </div>

    <!-- Right Form Panel -->
    <div class="auth-panel">
      <div class="auth-card">
        <div class="mode-switch">
          <button :class="['mode-btn', mode === 'login' ? 'active' : '']" @click="switchMode('login')">
            账号登录
          </button>
          <button :class="['mode-btn', mode === 'register' ? 'active' : '']" @click="switchMode('register')">
            注册新角色账号
          </button>
        </div>

        <!-- LOGIN FORM -->
        <div v-if="mode === 'login'" class="form-body">
          <div class="form-head">
            <h2>欢迎回到优脉云工作台</h2>
            <p>登录不同角色账号，实时体验多店铺数据权限与 AI 跨店越权拦截</p>
          </div>

          <el-form :model="loginForm" label-position="top" @submit.prevent>
            <el-form-item label="登录账号">
              <el-input
                v-model="loginForm.username"
                size="large"
                placeholder="请输入用户名（如 admin / ops_us / ops_sea）"
                prefix-icon="User"
                clearable
              />
            </el-form-item>
            <el-form-item label="登录密码">
              <el-input
                v-model="loginForm.password"
                size="large"
                type="password"
                show-password
                placeholder="请输入密码（演示账号默认 123456）"
                prefix-icon="Lock"
                @keyup.enter="handleLogin"
              />
            </el-form-item>
            <el-button
              type="primary"
              size="large"
              native-type="button"
              class="submit-btn"
              :loading="loading"
              @click="handleLogin"
            >
              安全登录（签发 JWT）
            </el-button>
          </el-form>

          <div class="divider-line">
            <span>一键体验预置跨境角色（密码 123456）</span>
          </div>

          <div class="quick-roles">
            <div
              v-for="preset in quickPresets"
              :key="preset.username"
              class="quick-role-item"
              @click="quickSignIn(preset.username)"
            >
              <div class="qr-top">
                <span class="qr-dot" :style="{ background: preset.color }"></span>
                <span class="qr-name">{{ preset.title }}</span>
                <span class="qr-tag">{{ preset.role }}</span>
              </div>
              <div class="qr-scope">{{ preset.scope }}</div>
            </div>
          </div>
        </div>

        <!-- REGISTER FORM -->
        <div v-else class="form-body">
          <div class="form-head">
            <h2>创建专属跨境 ERP 角色账号</h2>
            <p>自由选择企业角色与授权店铺，注册后立即签发 JWT 并持久化入库</p>
          </div>

          <el-form :model="regForm" label-position="top" size="default" @submit.prevent>
            <div class="two-col">
              <el-form-item label="用户名（字母/数字/下划线）">
                <el-input v-model="regForm.username" placeholder="如 finance_li" prefix-icon="User" />
              </el-form-item>
              <el-form-item label="显示昵称">
                <el-input v-model="regForm.nickname" placeholder="如 李财务(华南区)" prefix-icon="Avatar" />
              </el-form-item>
            </div>
            <div class="two-col">
              <el-form-item label="登录密码（至少 6 位）">
                <el-input v-model="regForm.password" type="password" show-password placeholder="至少 6 位" prefix-icon="Lock" />
              </el-form-item>
              <el-form-item label="确认密码">
                <el-input v-model="regForm.confirmPassword" type="password" show-password placeholder="再次输入密码" prefix-icon="Key" />
              </el-form-item>
            </div>

            <el-form-item label="选择业务角色（决定菜单操作权限）">
              <div class="role-grid">
                <div
                  v-for="r in roleOptions"
                  :key="r.code"
                  :class="['role-card', regForm.roleCode === r.code ? 'selected' : '']"
                  @click="selectRegRole(r.code)"
                >
                  <div class="rc-top">
                    <span class="rc-name">{{ r.name }}</span>
                    <span class="rc-badge">{{ r.badge }}</span>
                  </div>
                  <div class="rc-desc">{{ r.desc }}</div>
                </div>
              </div>
            </el-form-item>

            <el-form-item label="授权访问店铺（决定订单/毛利/AI 查数数据边界）">
              <div v-if="regForm.roleCode === 'ADMIN'" class="admin-shop-lock">
                <el-icon><Unlock /></el-icon>
                <span>超级管理员自动拥有全部跨境店铺（Amazon US / TikTok US / Shopee SG）最高数据权限</span>
              </div>
              <el-checkbox-group v-else v-model="regForm.shopIds" class="shop-checks">
                <el-checkbox v-for="s in shopOptions" :key="s.id" :value="s.id" border size="small">
                  {{ s.id }} · {{ s.platform }}-{{ s.site }} ({{ s.currency }})
                </el-checkbox>
              </el-checkbox-group>
            </el-form-item>

            <el-button
              type="primary"
              size="large"
              native-type="button"
              class="submit-btn"
              :loading="loading"
              @click="handleRegister"
            >
              立即注册并进入工作台
            </el-button>
          </el-form>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import http from '../api/http'
import { useUserStore } from '../stores/userStore'

const route = useRoute()
const router = useRouter()
const userStore = useUserStore()

const mode = ref<'login' | 'register'>(route.meta?.mode === 'register' ? 'register' : 'login')
const loading = ref(false)

const loginForm = reactive({
  username: 'admin',
  password: ''
})

const regForm = reactive({
  username: '',
  nickname: '',
  password: '',
  confirmPassword: '',
  roleCode: 'FINANCE',
  shopIds: [101, 102] as number[]
})

const roleOptions = ref<any[]>([
  { code: 'ADMIN', name: '超级管理员', badge: '全店全权', desc: '全部跨境店铺、推单、财务与 AI 知识库版本治理' },
  { code: 'OPS', name: '跨境运营专员', badge: '运营履约', desc: '授权店铺接单、海外仓推单与调价；禁财务结算' },
  { code: 'CS', name: '跨境售后客服', badge: '只读咨询', desc: '授权店铺订单追踪与 AI 政策问答；禁推单与改价' },
  { code: 'FINANCE', name: '跨境财务专员', badge: '对账毛利', desc: '多币种财务对账与异常运费核查；禁推单与改库存' }
])

const shopOptions = ref<any[]>([
  { id: 101, shopName: 'StarSea Amazon US', platform: 'AMAZON', site: 'US', currency: 'USD' },
  { id: 102, shopName: 'StarSea TikTok US', platform: 'TIKTOK', site: 'US', currency: 'USD' },
  { id: 103, shopName: 'StarSea Shopee SG', platform: 'SHOPEE', site: 'SG', currency: 'SGD' }
])

const quickPresets = [
  { username: 'admin', title: '王老板', role: 'ADMIN', scope: '全店铺 (101/102/103)', color: '#6366f1' },
  { username: 'ops_us', title: '张运营', role: 'OPS', scope: '仅美区 (101/102)', color: '#0ea5e9' },
  { username: 'ops_sea', title: '陈客服', role: 'CS', scope: '仅新加坡 (103)', color: '#10b981' }
]

watch(
  () => route.path,
  (p) => {
    mode.value = p === '/register' ? 'register' : 'login'
  }
)

function switchMode(next: 'login' | 'register') {
  mode.value = next
  router.replace(next === 'register' ? '/register' : '/login')
}

function selectRegRole(code: string) {
  regForm.roleCode = code
  if (code === 'CS') regForm.shopIds = [103]
  else if (code === 'OPS') regForm.shopIds = [101, 102]
  else if (code === 'FINANCE') regForm.shopIds = [101, 102, 103]
}

async function handleLogin() {
  if (loading.value) return
  if (!loginForm.username.trim() || !loginForm.password) {
    ElMessage.warning('请输入账号和密码')
    return
  }
  loading.value = true
  try {
    const user = await userStore.login(loginForm.username.trim(), loginForm.password)
    ElMessage.success(`欢迎回来，${user.nickname}（${user.roleName}）`)
    const redirect = (route.query.redirect as string) || '/'
    router.push(redirect)
  } finally {
    loading.value = false
  }
}

async function quickSignIn(username: string) {
  loginForm.username = username
  loginForm.password = '123456'
  await handleLogin()
}

async function handleRegister() {
  if (loading.value) return
  if (!regForm.username.trim() || !regForm.password) {
    ElMessage.warning('请填写完整的用户名和密码')
    return
  }
  if (regForm.password.length < 6) {
    ElMessage.warning('密码长度不能少于 6 位')
    return
  }
  if (regForm.password !== regForm.confirmPassword) {
    ElMessage.warning('两次输入的密码不一致')
    return
  }
  if (regForm.roleCode !== 'ADMIN' && regForm.shopIds.length === 0) {
    ElMessage.warning('请至少勾选 1 个授权店铺')
    return
  }
  loading.value = true
  try {
    const user = await userStore.register({
      username: regForm.username.trim(),
      password: regForm.password,
      nickname: regForm.nickname.trim() || regForm.username.trim(),
      roleCode: regForm.roleCode,
      shopIds: regForm.roleCode === 'ADMIN' ? [] : regForm.shopIds
    })
    ElMessage.success(`注册成功！已自动登录为 ${user.nickname}（${user.roleName}）`)
    router.push('/')
  } finally {
    loading.value = false
  }
}

onMounted(async () => {
  try {
    const opts = await http.get<{ roles: any[]; shops: any[] }>('/auth/register-options')
    if (opts?.roles?.length) roleOptions.value = opts.roles
    if (opts?.shops?.length) shopOptions.value = opts.shops
  } catch {
    // Fallback defaults already set
  }
})
</script>

<style scoped>
.auth-shell {
  min-height: 100vh;
  display: flex;
  background: #070c18;
}

.auth-hero {
  flex: 1.15;
  background: radial-gradient(circle at 18% 20%, #1e1b4b 0%, #0b1120 48%, #050814 100%);
  color: #f8fafc;
  padding: 42px 54px 28px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  position: relative;
  overflow: hidden;
  border-right: 1px solid rgba(148, 163, 184, 0.12);
}

.ambient-orb {
  position: absolute;
  border-radius: 999px;
  filter: blur(70px);
  pointer-events: none;
  opacity: 0.45;
  animation: floatOrb 10s ease-in-out infinite alternate;
}
.orb-1 {
  width: 340px;
  height: 340px;
  background: #4f46e5;
  top: -110px;
  right: -80px;
}
.orb-2 {
  width: 280px;
  height: 280px;
  background: #0ea5e9;
  bottom: -90px;
  left: -60px;
  animation-delay: 2s;
}
@keyframes floatOrb {
  from { transform: translate(0, 0) scale(1); }
  to { transform: translate(18px, -16px) scale(1.08); }
}

.hero-content {
  position: relative;
  z-index: 2;
  max-width: 560px;
}

.hero-brand {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 34px;
}
.brand-title {
  font-size: 18px;
  font-weight: 700;
  letter-spacing: 0.3px;
}
.brand-sub {
  font-size: 10px;
  letter-spacing: 1.6px;
  color: #94a3b8;
  margin-top: 2px;
}

.hero-headline {
  font-size: 36px;
  line-height: 1.24;
  font-weight: 800;
  margin: 0 0 16px;
  letter-spacing: -0.02em;
}
.gradient-text {
  background: linear-gradient(90deg, #38bdf8 0%, #818cf8 55%, #c084fc 100%);
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
}

.hero-desc {
  font-size: 14px;
  line-height: 1.75;
  color: #cbd5e1;
  margin: 0 0 28px;
}

.route-card {
  background: rgba(15, 23, 42, 0.62);
  border: 1px solid rgba(148, 163, 184, 0.18);
  backdrop-filter: blur(12px);
  border-radius: 16px;
  padding: 16px 18px 10px;
  margin-bottom: 22px;
}
.route-header {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: #94a3b8;
  margin-bottom: 8px;
}
.live-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #10b981;
  box-shadow: 0 0 0 4px rgba(16, 185, 129, 0.25);
}
.route-svg {
  width: 100%;
  height: 118px;
}
.dash-anim {
  animation: dashFlow 18s linear infinite;
}
@keyframes dashFlow {
  to { stroke-dashoffset: -220; }
}

.hero-metrics {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 12px;
}
.metric-pill {
  background: rgba(255, 255, 255, 0.045);
  border: 1px solid rgba(148, 163, 184, 0.15);
  border-radius: 12px;
  padding: 12px 14px;
}
.metric-num {
  font-size: 19px;
  font-weight: 800;
  color: #f8fafc;
}
.metric-lbl {
  font-size: 11.5px;
  color: #94a3b8;
  margin-top: 3px;
}

.hero-footer {
  position: relative;
  z-index: 2;
  font-size: 12px;
  color: #64748b;
  margin-top: 24px;
}

/* Right Auth Panel */
.auth-panel {
  flex: 0.95;
  background: linear-gradient(180deg, #f8fafc 0%, #eef2ff 100%);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 28px 34px;
  overflow-y: auto;
}

.auth-card {
  width: 100%;
  max-width: 490px;
  background: rgba(255, 255, 255, 0.96);
  border: 1px solid rgba(15, 23, 42, 0.08);
  border-radius: 20px;
  padding: 28px 30px;
  box-shadow: 0 24px 54px -24px rgba(15, 23, 42, 0.22);
}

.mode-switch {
  display: grid;
  grid-template-columns: 1fr 1fr;
  background: #f1f5f9;
  padding: 4px;
  border-radius: 12px;
  margin-bottom: 22px;
}
.mode-btn {
  border: none;
  background: transparent;
  padding: 9px 12px;
  border-radius: 9px;
  font-size: 13.5px;
  font-weight: 600;
  color: #64748b;
  cursor: pointer;
  transition: all 0.2s ease;
}
.mode-btn.active {
  background: #ffffff;
  color: #0f172a;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.08);
}

.form-head h2 {
  margin: 0 0 6px;
  font-size: 21px;
  font-weight: 800;
  color: #0f172a;
}
.form-head p {
  margin: 0 0 20px;
  font-size: 12.5px;
  color: #64748b;
  line-height: 1.5;
}

.submit-btn {
  width: 100%;
  height: 44px;
  font-size: 14.5px;
  font-weight: 600;
  border-radius: 10px;
  margin-top: 4px;
}

.divider-line {
  display: flex;
  align-items: center;
  margin: 22px 0 14px;
  color: #94a3b8;
  font-size: 12px;
}
.divider-line::before,
.divider-line::after {
  content: "";
  flex: 1;
  height: 1px;
  background: #e2e8f0;
}
.divider-line span {
  padding: 0 10px;
}

.quick-roles {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}
.quick-role-item {
  border: 1px solid #e2e8f0;
  border-radius: 11px;
  padding: 10px 10px;
  background: #f8fafc;
  cursor: pointer;
  transition: all 0.18s ease;
}
.quick-role-item:hover {
  border-color: #4f46e5;
  background: #eef2ff;
  transform: translateY(-2px);
}
.qr-top {
  display: flex;
  align-items: center;
  gap: 5px;
  margin-bottom: 4px;
}
.qr-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
}
.qr-name {
  font-size: 13px;
  font-weight: 700;
  color: #0f172a;
}
.qr-tag {
  margin-left: auto;
  font-size: 10px;
  font-weight: 600;
  color: #4f46e5;
  background: #e0e7ff;
  padding: 1px 5px;
  border-radius: 4px;
}
.qr-scope {
  font-size: 11px;
  color: #64748b;
}

.two-col {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.role-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
  width: 100%;
}
.role-card {
  border: 1.5px solid #e2e8f0;
  border-radius: 10px;
  padding: 9px 10px;
  cursor: pointer;
  transition: all 0.16s ease;
  background: #ffffff;
}
.role-card:hover {
  border-color: #818cf8;
}
.role-card.selected {
  border-color: #4f46e5;
  background: linear-gradient(135deg, #eef2ff 0%, #f0f9ff 100%);
  box-shadow: 0 4px 12px -4px rgba(79, 70, 229, 0.28);
}
.rc-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 4px;
}
.rc-name {
  font-size: 12.5px;
  font-weight: 700;
  color: #0f172a;
}
.rc-badge {
  font-size: 10px;
  padding: 1px 6px;
  border-radius: 99px;
  background: #e0e7ff;
  color: #4338ca;
  font-weight: 600;
}
.rc-desc {
  font-size: 11px;
  color: #64748b;
  line-height: 1.4;
}

.admin-shop-lock {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 8px;
  background: #eef2ff;
  border: 1px dashed #818cf8;
  color: #3730a3;
  border-radius: 9px;
  padding: 9px 12px;
  font-size: 12px;
  line-height: 1.4;
}

.shop-checks {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

@media (max-width: 820px) {
  .auth-hero {
    display: none;
  }
}
</style>
