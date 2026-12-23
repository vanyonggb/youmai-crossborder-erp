<template>
  <div>
    <div class="page-hero">
      <div class="hero-row">
        <div>
          <h2 class="h-title">跨境订单履约与 COLA 状态机管控中心</h2>
          <p class="h-desc">
            强制按当前登录角色的授权店铺过滤数据 · 内置阿里 COLA StateMachine 合法流转约束 + 条件乐观锁防并发错发
          </p>
        </div>
        <el-space wrap>
          <el-tag v-if="!canFulfill" type="warning" effect="dark">当前角色仅只读浏览（禁止推单/取消）</el-tag>
          <el-button type="primary" @click="openRulesDrawer">动态分仓规则引擎 (热更新)</el-button>
          <el-button class="ghost-btn" @click="scanOverdue">扫描 15 天未妥投异常单</el-button>
        </el-space>
      </div>
    </div>

    <div class="page-card">
      <div class="toolbar">
        <el-form :inline="true" :model="query" size="default" style="margin-bottom: 0">
          <el-form-item>
            <el-input v-model="query.keyword" placeholder="搜索 ERP 单号 / 平台单号 / 买家" prefix-icon="Search" clearable style="width: 245px" />
          </el-form-item>
          <el-form-item>
            <el-select v-model="query.platform" style="width: 130px">
              <el-option value="ALL" label="全部平台" />
              <el-option value="AMAZON" label="Amazon" />
              <el-option value="TIKTOK" label="TikTok" />
              <el-option value="SHOPEE" label="Shopee" />
            </el-select>
          </el-form-item>
          <el-form-item>
            <el-select v-model="query.status" style="width: 165px">
              <el-option value="ALL" label="全部订单状态" />
              <el-option value="WAIT_ALLOCATE" label="待分仓 WAIT_ALLOCATE" />
              <el-option value="MANUAL_HOLD" label="人工审单 MANUAL_HOLD" />
              <el-option value="SHIPPED" label="已发货 SHIPPED" />
              <el-option value="COMPLETED" label="已完成 COMPLETED" />
              <el-option value="CANCELLED" label="已取消 CANCELLED" />
            </el-select>
          </el-form-item>
          <el-form-item>
            <el-button type="primary" @click="loadOrders">检索订单</el-button>
          </el-form-item>
        </el-form>
        <span class="scope-hint">当前视角仅展示：{{ userStore.shopScopeText }}</span>
      </div>

      <el-table :data="rows" stripe size="small">
        <el-table-column label="ERP 单号 / 平台单号" min-width="190">
          <template #default="{ row }">
            <div style="font-weight: 700; color: #0f172a">{{ row.order.orderNo }}</div>
            <div style="font-size: 11.5px; color: #64748b">{{ row.order.platformOrderId }}</div>
          </template>
        </el-table-column>
        <el-table-column label="渠道 / 店铺" width="130">
          <template #default="{ row }">
            <el-tag size="small" effect="light">{{ row.order.platform }}-{{ row.order.site }}</el-tag>
            <div style="font-size: 11px; color: #64748b; margin-top: 3px">Shop #{{ row.order.shopId }}</div>
          </template>
        </el-table-column>
        <el-table-column label="状态机节点" width="150">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.order.orderStatus)" size="small" effect="light">{{ row.order.orderStatus }}</el-tag>
            <div v-if="row.order.holdReason" class="hold-tip">{{ row.order.holdReason }}</div>
          </template>
        </el-table-column>
        <el-table-column label="商品明细" min-width="135">
          <template #default="{ row }">
            <div v-for="it in row.items" :key="it.id" style="font-size: 12px; font-weight: 500">
              {{ it.skuCode }} × {{ it.qty }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="金额 / 目的国" width="115">
          <template #default="{ row }">
            <div class="tabular-nums" style="font-weight: 700">{{ row.order.totalAmount }} {{ row.order.currency }}</div>
            <div style="font-size: 11px; color: #64748b">{{ row.order.countryCode }} · {{ row.order.buyerName }}</div>
          </template>
        </el-table-column>
        <el-table-column label="尾程物流运单" min-width="180">
          <template #default="{ row }">
            <template v-if="row.shipment">
              <div style="font-weight: 600; font-size: 12px">{{ row.shipment.carrierCode }} · {{ row.shipment.trackingNo }}</div>
              <div style="font-size: 11px; color: #059669">
                回传: {{ row.shipment.platformCallbackStatus }} · {{ row.shipment.deliverStatus }}
              </div>
            </template>
            <span v-else style="font-size: 12px; color: #94a3b8">尚未推送海外仓</span>
          </template>
        </el-table-column>
        <el-table-column label="履约操作" width="225" fixed="right">
          <template #default="{ row }">
            <el-space wrap :size="6">
              <el-button
                v-if="row.order.orderStatus === 'WAIT_ALLOCATE' || row.order.orderStatus === 'MANUAL_HOLD'"
                size="small"
                type="primary"
                :disabled="!canFulfill"
                @click="pushWms(row.order)"
              >
                {{ row.order.orderStatus === 'MANUAL_HOLD' ? '人工放行推单' : '推海外仓出库' }}
              </el-button>
              <el-button
                v-if="row.order.orderStatus === 'SHIPPED'"
                size="small"
                type="success"
                plain
                :disabled="!canFulfill"
                @click="completeOrder(row.order.orderNo)"
              >
                确认妥投
              </el-button>
              <el-button
                v-if="['WAIT_PAY', 'WAIT_ALLOCATE', 'MANUAL_HOLD'].includes(row.order.orderStatus)"
                size="small"
                type="danger"
                plain
                :disabled="!canFulfill"
                @click="cancelOrder(row.order.orderNo)"
              >
                取消释锁
              </el-button>
              <el-button size="small" link type="primary" @click="viewLogs(row.order.orderNo)">状态日志</el-button>
              <el-button
                v-if="row.shipment"
                size="small"
                link
                type="success"
                @click="openTrackDrawer(row.order.orderNo)"
              >
                尾程轨迹
              </el-button>
            </el-space>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-drawer v-model="drawerVisible" :title="`COLA 状态机审计轨迹 — ${currentOrderNo}`" size="460px">
      <el-timeline>
        <el-timeline-item v-for="log in logs" :key="log.id" :timestamp="log.createTime" placement="top" type="primary">
          <div style="font-weight: 700; color: #0f172a">
            {{ log.fromStatus }} → {{ log.toStatus }}
            <el-tag size="small" style="margin-left: 6px">{{ log.eventType }}</el-tag>
          </div>
          <div style="font-size: 12px; color: #475569; margin-top: 4px">
            操作人：{{ log.operator }} | {{ log.remark }}
          </div>
        </el-timeline-item>
      </el-timeline>
    </el-drawer>

    <!-- Dynamic Routing Rules Hot-Reload Drawer -->
    <el-drawer v-model="rulesDrawer" title="动态分仓规则引擎（改配置热刷 Redis 不发版）" size="600px">
      <div style="margin-bottom: 14px; display: flex; justify-content: space-between; align-items: center">
        <span style="font-size: 12.5px; color: #64748b">按目的国 + 最大重量 + 优先级匹配首选海外仓</span>
        <el-button size="small" type="primary" :disabled="!canFulfill" @click="addRuleFormVisible = !addRuleFormVisible">
          ＋ 新增分仓规则
        </el-button>
      </div>
      <el-form v-if="addRuleFormVisible" :model="newRule" size="small" label-width="85px" style="background: #f8fafc; padding: 12px; border-radius: 10px; margin-bottom: 14px">
        <el-form-item label="规则名称"><el-input v-model="newRule.ruleName" placeholder="如 加拿大订单优先美西仓" /></el-form-item>
        <el-form-item label="目的国代码"><el-input v-model="newRule.countryCode" placeholder="如 CA / UK / AU" /></el-form-item>
        <el-form-item label="首选海外仓">
          <el-select v-model="newRule.priorityWarehouseId" style="width: 100%">
            <el-option :value="301" label="301 · US_WEST (美西洛杉矶仓)" />
            <el-option :value="302" label="302 · SEA_SG (新加坡樟宜仓)" />
          </el-select>
        </el-form-item>
        <el-form-item label="最大重量(g)"><el-input-number v-model="newRule.maxWeightG" :min="500" :step="1000" /></el-form-item>
        <el-button size="small" type="primary" @click="saveNewRule">保存并热刷 Redis 缓存</el-button>
      </el-form>
      <el-table :data="routingRules" stripe size="small">
        <el-table-column prop="ruleName" label="规则名称" min-width="145" />
        <el-table-column prop="countryCode" label="目的国" width="75" />
        <el-table-column prop="priorityWarehouseId" label="首选仓ID" width="85" />
        <el-table-column prop="maxWeightG" label="限重(g)" width="85" />
        <el-table-column label="操作" width="70">
          <template #default="{ row }">
            <el-button size="small" link type="danger" :disabled="!canFulfill" @click="deleteRule(row.id)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-drawer>

    <!-- Last-Mile Tracking Timeline & Claim Drawer -->
    <el-drawer v-model="trackDrawer" :title="`尾程承运商物流轨迹 — ${trackOrderNo}`" size="500px">
      <div v-if="trackData?.shipment" style="background: #f8fafc; padding: 12px 14px; border-radius: 10px; margin-bottom: 14px">
        <div style="font-weight: 700; color: #0f172a">
          {{ trackData.shipment.carrierCode }} · {{ trackData.shipment.trackingNo }}
        </div>
        <div style="font-size: 12px; color: #64748b; margin-top: 4px">
          派送状态：<b>{{ trackData.shipment.deliverStatus }}</b> | 丢件开查：<b>{{ trackData.shipment.claimStatus || 'NONE' }}</b>
        </div>
        <div style="margin-top: 10px; display: flex; gap: 8px">
          <el-button size="small" type="primary" @click="syncTrackNow">主动拉取下一条承运商轨迹 (幂等)</el-button>
          <el-button size="small" type="danger" plain :disabled="!canFulfill" @click="fileClaimNow">发起海外仓丢件 Claim</el-button>
        </div>
      </div>
      <el-timeline>
        <el-timeline-item
          v-for="t in trackData?.tracks || []"
          :key="t.id"
          :timestamp="t.eventTimeUtc + ' UTC'"
          placement="top"
          :type="t.nodeCode === 'DELIVERED' ? 'success' : 'primary'"
        >
          <div style="font-weight: 700">{{ t.nodeTitle }}</div>
          <div style="font-size: 12px; color: #64748b; margin-top: 2px">{{ t.location }} ({{ t.nodeCode }})</div>
        </el-timeline-item>
      </el-timeline>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import http from '../api/http'
import { useUserStore } from '../stores/userStore'

const userStore = useUserStore()
const canFulfill = computed(() => userStore.hasPermission('oms:fulfill'))

const rows = ref<any[]>([])
const drawerVisible = ref(false)
const currentOrderNo = ref('')
const logs = ref<any[]>([])

const rulesDrawer = ref(false)
const routingRules = ref<any[]>([])
const addRuleFormVisible = ref(false)
const newRule = reactive({
  ruleName: '加拿大订单优先美西仓',
  countryCode: 'CA',
  priorityWarehouseId: 301,
  maxWeightG: 12000,
  priorityNo: 2,
  enabled: 1
})

const trackDrawer = ref(false)
const trackOrderNo = ref('')
const trackData = ref<any>(null)

const query = reactive({
  keyword: '',
  platform: 'ALL',
  status: 'ALL'
})

function statusTag(s: string) {
  if (s === 'SHIPPED' || s === 'COMPLETED') return 'success'
  if (s === 'MANUAL_HOLD') return 'danger'
  if (s === 'WAIT_ALLOCATE') return 'warning'
  return 'info'
}

async function loadOrders() {
  rows.value = await http.get('/oms/orders', { params: query })
}

async function pushWms(order: any) {
  const whId = order.warehouseId || (order.countryCode === 'SG' ? 302 : 301)
  const res = await http.post(`/oms/orders/${order.orderNo}/push-wms?warehouseId=${whId}`)
  ElMessage.success(
    `推海外仓(${res.warehouseCode})成功！运单：${res.carrierCode} ${res.trackingNo}，回传平台：${res.platformCallbackStatus}`
  )
  await loadOrders()
}

async function cancelOrder(orderNo: string) {
  await http.post(`/oms/orders/${orderNo}/cancel`)
  ElMessage.warning(`订单 ${orderNo} 已取消，预占海外仓库存已原子释放`)
  await loadOrders()
}

async function completeOrder(orderNo: string) {
  await http.post(`/oms/orders/${orderNo}/complete`)
  ElMessage.success(`订单 ${orderNo} 已确认签收妥投`)
  await loadOrders()
}

async function viewLogs(orderNo: string) {
  currentOrderNo.value = orderNo
  logs.value = await http.get(`/oms/orders/${orderNo}/logs`)
  drawerVisible.value = true
}

async function scanOverdue() {
  const overdue = await http.post('/oms/shipments/scan-overdue')
  ElMessage.info(`扫描完成：发现 ${overdue.length} 笔发货超 15 天未妥投异常单`)
}

async function openRulesDrawer() {
  routingRules.value = await http.get('/logistics/rules')
  rulesDrawer.value = true
}

async function saveNewRule() {
  await http.post('/logistics/rules', newRule)
  ElMessage.success('动态分仓规则已保存并热刷新 Redis 缓存，新订单立即生效')
  addRuleFormVisible.value = false
  routingRules.value = await http.get('/logistics/rules')
}

async function deleteRule(id: number) {
  await http.delete(`/logistics/rules/${id}`)
  ElMessage.warning('已删除分仓规则')
  routingRules.value = await http.get('/logistics/rules')
}

async function openTrackDrawer(orderNo: string) {
  trackOrderNo.value = orderNo
  trackData.value = await http.get(`/logistics/tracks/${orderNo}`)
  trackDrawer.value = true
}

async function syncTrackNow() {
  trackData.value = await http.post(`/logistics/tracks/${trackOrderNo.value}/sync`)
  ElMessage.success(`承运商轨迹已幂等同步，新增节点 ${trackData.value.newlyAddedNodes ?? 0} 条`)
  await loadOrders()
}

async function fileClaimNow() {
  await http.post(`/logistics/shipments/${trackOrderNo.value}/claim`)
  ElMessage.warning('已向海外仓及承运商发起丢件开查索赔 (CLAIM_OPEN)')
  trackData.value = await http.get(`/logistics/tracks/${trackOrderNo.value}`)
  await loadOrders()
}

onMounted(loadOrders)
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
.toolbar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 14px;
}
.scope-hint {
  font-size: 12px;
  color: #64748b;
  background: #f8fafc;
  padding: 5px 10px;
  border-radius: 8px;
}
.hold-tip {
  font-size: 11px;
  color: #e11d48;
  margin-top: 3px;
  line-height: 1.35;
}
</style>
