<template>
  <div>
    <div class="page-hero">
      <div class="hero-row">
        <div>
          <h2 class="h-title">多平台渠道适配网关 & 店铺 OAuth 授权</h2>
          <p class="h-desc">
            策略模式隔离 Amazon SP-API / TikTok Shop / Shopee Open API 异构报文、HMAC 验签、UTC 时区与 OAuth Token 分布式锁自动续期
          </p>
        </div>
        <el-space wrap>
          <el-button type="primary" :disabled="!canManage" @click="refreshExpiring">批量续期临期 Token</el-button>
          <el-button class="ghost-btn" :disabled="!canManage" @click="toggle429">模拟下一次 429 限流</el-button>
        </el-space>
      </div>
    </div>

    <!-- Platform Store Cards -->
    <div class="shop-grid">
      <div v-for="s in shops" :key="s.id" class="shop-card">
        <div class="shop-accent" :style="{ background: platformGradient(s.platform) }"></div>
        <div class="shop-body">
          <div class="shop-head">
            <span class="plat-pill" :style="{ background: platformGradient(s.platform) }">
              {{ s.platform }} · {{ s.site }}
            </span>
            <el-tag :type="s.authStatus === 'NORMAL' ? 'success' : 'danger'" size="small" effect="light">
              {{ s.authStatus === 'NORMAL' ? 'OAuth 正常' : s.authStatus }}
            </el-tag>
          </div>
          <div class="shop-name">{{ s.shopName }}</div>
          <div class="shop-meta">
            <span>店铺 ID：<b>{{ s.id }}</b></span>
            <span>结算币种：<b>{{ s.currency }}</b></span>
          </div>
          <div class="shop-expire">Token 过期 (UTC)：{{ s.tokenExpireAt }}</div>
          <div class="shop-foot">
            <el-button size="small" type="primary" plain :disabled="!canManage" @click="refreshSingle(s.id)">
              刷新 OAuth Access Token
            </el-button>
          </div>
        </div>
      </div>
    </div>

    <!-- Webhook Simulator Studio -->
    <div class="page-card">
      <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; flex-wrap: wrap; gap: 8px">
        <div>
          <div class="page-title">沙箱 Webhook 实时接单模拟器</div>
          <div class="page-subtitle">一键构造平台原始报文并附带 HMAC-SHA256 签名，验证标准化入库、重复单幂等拦截与 PO BOX 审单挂起</div>
        </div>
        <el-tag v-if="!canManage" type="warning" size="small">当前角色仅可预览店铺，不可触发模拟接单</el-tag>
      </div>

      <el-form :inline="true" :model="simForm" size="default">
        <el-form-item label="目标店铺">
          <el-select v-model="simForm.shopId" style="width: 215px">
            <el-option :value="101" label="101 · Amazon US (USD)" />
            <el-option :value="102" label="102 · TikTok US (USD)" />
            <el-option :value="103" label="103 · Shopee SG (SGD)" />
          </el-select>
        </el-form-item>
        <el-form-item label="商品 SKU">
          <el-select v-model="simForm.skuCode" style="width: 170px">
            <el-option value="SKU-A01" label="SKU-A01 无线充(黑)" />
            <el-option value="SKU-A02" label="SKU-A02 无线充(白)" />
            <el-option value="SKU-B01" label="SKU-B01 瑜伽垫" />
            <el-option value="SKU-C01" label="SKU-C01 宠物饮水机" />
          </el-select>
        </el-form-item>
        <el-form-item label="数量">
          <el-input-number v-model="simForm.qty" :min="1" :max="20" style="width: 105px" />
        </el-form-item>
        <el-form-item label="自定义平台单号">
          <el-input v-model="simForm.platformOrderId" placeholder="留空自动生成(填旧号测幂等)" style="width: 215px" clearable />
        </el-form-item>
        <el-form-item>
          <el-checkbox v-model="simForm.poBox">模拟 PO BOX 地址(挂起人工审单)</el-checkbox>
        </el-form-item>
        <el-form-item>
          <el-button type="primary" :disabled="!canManage" :loading="simLoading" @click="simulateOrder">
            发送模拟 Webhook 订单
          </el-button>
        </el-form-item>
      </el-form>

      <el-alert
        v-if="lastResult"
        :type="lastResult.ingestResult?.idempotentHit ? 'warning' : 'success'"
        show-icon
        style="margin-top: 12px; border-radius: 10px"
        :title="
          lastResult.ingestResult?.idempotentHit
            ? `幂等拦截生效！平台单号已存在，直接返回原 ERP 单号：${lastResult.ingestResult.orderNo}`
            : `标准化落单成功！ERP 单号：${lastResult.ingestResult.orderNo} | 初始状态：${lastResult.ingestResult.orderStatus} ${
                lastResult.ingestResult.holdReason ? '| 挂起原因：' + lastResult.ingestResult.holdReason : ''
              }`
        "
      >
        <template #default>
          <div style="margin-top: 6px; font-size: 12px">
            <span>HMAC-SHA256 签名验证通过：<code>{{ lastResult.signature?.slice(0, 28) }}...</code></span>
            <el-button
              size="small"
              link
              type="primary"
              style="margin-left: 12px"
              @click="simForm.platformOrderId = lastResult.normalizedOrder.platformOrderId"
            >
              回填该平台单号再次推送（测试重复回调防重单）
            </el-button>
          </div>
        </template>
      </el-alert>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import http from '../api/http'
import { useUserStore } from '../stores/userStore'

const userStore = useUserStore()
const canManage = computed(() => userStore.hasPermission('channel:manage'))

const shops = ref<any[]>([])
const simLoading = ref(false)
const lastResult = ref<any>(null)
const simForm = reactive({
  shopId: 101,
  skuCode: 'SKU-A01',
  qty: 1,
  paid: true,
  poBox: false,
  platformOrderId: ''
})

function platformGradient(p: string) {
  if (p === 'AMAZON') return 'linear-gradient(135deg, #f59e0b, #ea580c)'
  if (p === 'TIKTOK') return 'linear-gradient(135deg, #0f172a, #0ea5e9)'
  return 'linear-gradient(135deg, #f43f5e, #fb7185)'
}

async function loadShops() {
  shops.value = await http.get('/channel/shops')
}

async function refreshSingle(shopId: number) {
  const res = await http.post(`/channel/shops/${shopId}/refresh-token`)
  ElMessage.success(`店铺 ${res.shopName} Token 刷新状态：${res.status}`)
  await loadShops()
}

async function refreshExpiring() {
  const list = await http.post('/channel/tokens/refresh-expiring?aheadMinutes=120')
  ElMessage.success(`已扫描并刷新 ${list.length} 家临期授权店铺`)
  await loadShops()
}

async function toggle429() {
  await http.post('/channel/mock/toggle-429?enabled=true')
  ElMessage.warning('已开启下一次 429 限流模拟：前往【跨境订单与履约】推单即可观察指数退避自动恢复')
}

async function simulateOrder() {
  simLoading.value = true
  try {
    lastResult.value = await http.post('/channel/mock/simulate-order', simForm)
  } finally {
    simLoading.value = false
  }
}

onMounted(loadShops)
</script>

<style scoped>
.hero-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  position: relative;
  z-index: 2;
}
.h-title {
  margin: 0 0 6px;
  font-size: 20px;
  font-weight: 800;
}
.h-desc {
  margin: 0;
  font-size: 13px;
  color: #cbd5e1;
}
.ghost-btn {
  background: rgba(255, 255, 255, 0.08);
  border: 1px solid rgba(255, 255, 255, 0.24);
  color: #f8fafc;
}
.ghost-btn:hover {
  background: rgba(255, 255, 255, 0.16);
  color: #ffffff;
}

.shop-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(270px, 1fr));
  gap: 16px;
  margin-bottom: 18px;
}
.shop-card {
  background: #ffffff;
  border: 1px solid rgba(15, 23, 42, 0.08);
  border-radius: 14px;
  overflow: hidden;
  box-shadow: 0 8px 24px -16px rgba(15, 23, 42, 0.14);
  transition: transform 0.2s ease;
}
.shop-card:hover {
  transform: translateY(-2px);
}
.shop-accent {
  height: 5px;
}
.shop-body {
  padding: 16px 18px;
}
.shop-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}
.plat-pill {
  color: #ffffff;
  font-size: 11px;
  font-weight: 700;
  padding: 3px 9px;
  border-radius: 6px;
}
.shop-name {
  font-size: 16px;
  font-weight: 800;
  color: #0f172a;
  margin-bottom: 8px;
}
.shop-meta {
  display: flex;
  gap: 16px;
  font-size: 12.5px;
  color: #475569;
  margin-bottom: 6px;
}
.shop-expire {
  font-size: 11.5px;
  color: #64748b;
  margin-bottom: 12px;
}
.shop-foot {
  border-top: 1px dashed #e2e8f0;
  padding-top: 10px;
}
</style>
