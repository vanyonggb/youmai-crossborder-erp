<template>
  <div>
    <!-- Dark Obsidian Redis Lua Concurrency Arena -->
    <div class="page-hero">
      <div class="arena-top">
        <div>
          <div class="arena-badge">REDIS LUA ATOMIC PRE-RESERVATION ENGINE</div>
          <h2 class="h-title">海外仓共享库存中心 & 250 并发防超卖演练场</h2>
          <p class="h-desc">
            多渠道共享海外仓实物镜像 · Redis Lua 脚本原子锁库 + orderNo+skuId 幂等键防重扣 · 每日定时与第三方 WMS 平账
          </p>
        </div>
        <el-space wrap>
          <el-button type="warning" size="default" :loading="stressLoading" @click="runLuaStress">
            ⚡ 执行 250 并发抢 100 件 Lua 防超卖压测
          </el-button>
          <el-button class="ghost-btn" size="default" :loading="reconLoading" @click="runWmsReconcile">
            执行 WMS 实物日终对账
          </el-button>
        </el-space>
      </div>

      <!-- Live Benchmark Telemetry Strip -->
      <div v-if="stressReport" class="telemetry-strip">
        <div class="tele-item">
          <div class="tele-lbl">压测结论</div>
          <div class="tele-val" style="color: #34d399">{{ stressReport.passed ? 'PASS · 0 超卖' : 'FAILED' }}</div>
        </div>
        <div class="tele-item">
          <div class="tele-lbl">成功锁库 / 拦截</div>
          <div class="tele-val tabular-nums">{{ stressReport.successLockCount }} / {{ stressReport.outOfStockRejectedCount }}</div>
        </div>
        <div class="tele-item">
          <div class="tele-lbl">实测吞吐 QPS</div>
          <div class="tele-val tabular-nums" style="color: #38bdf8">{{ stressReport.achievedQps }} QPS</div>
        </div>
        <div class="tele-item">
          <div class="tele-lbl">总耗时</div>
          <div class="tele-val tabular-nums">{{ stressReport.elapsedMs }} ms</div>
        </div>
        <div class="tele-item">
          <div class="tele-lbl">同单重扣测试</div>
          <div class="tele-val" style="color: #fbbf24">返回 {{ stressReport.duplicateOrderRepeatCode }} (幂等拦截)</div>
        </div>
      </div>
    </div>

    <el-row :gutter="18">
      <el-col :xs="24" :lg="14">
        <div class="page-card">
          <div class="page-title" style="margin-bottom: 12px">海外仓共享库存镜像（inv_overseas_stock）</div>
          <el-table :data="stocks" stripe size="small">
            <el-table-column prop="warehouseCode" label="海外仓" width="105">
              <template #default="{ row }">
                <el-tag size="small" :type="row.warehouseCode === 'US_WEST' ? 'primary' : 'success'">
                  {{ row.warehouseCode }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="skuCode" label="SKU" width="95" />
            <el-table-column label="可售 / 预占占比" min-width="175">
              <template #default="{ row }">
                <div style="display: flex; justify-content: space-between; font-size: 11.5px; margin-bottom: 4px">
                  <span style="color: #059669; font-weight: 700">可售 {{ row.availableStock }}</span>
                  <span style="color: #d97706">锁定 {{ row.lockedStock }} / 实物 {{ row.physicalStock }}</span>
                </div>
                <el-progress
                  :percentage="calcAvailPct(row)"
                  :stroke-width="6"
                  :show-text="false"
                  :color="calcAvailPct(row) < 20 ? '#f43f5e' : '#10b981'"
                />
              </template>
            </el-table-column>
            <el-table-column prop="reconcileDiff" label="盘差" width="75" align="center">
              <template #default="{ row }">
                <el-tag :type="row.reconcileDiff === 0 ? 'info' : 'danger'" size="small">
                  {{ row.reconcileDiff }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>
        </div>

        <div class="page-card">
          <div class="page-title" style="margin-bottom: 12px">库存变动幂等流水（inv_stock_flow）</div>
          <el-table :data="flows" stripe size="small" max-height="290">
            <el-table-column prop="orderNo" label="单号/批次" min-width="150" />
            <el-table-column prop="skuCode" label="SKU" width="90" />
            <el-table-column prop="bizType" label="类型" width="95">
              <template #default="{ row }">
                <el-tag size="small" :type="row.bizType === 'LOCK' ? 'warning' : row.bizType === 'RELEASE' ? 'success' : 'info'">
                  {{ row.bizType }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="changeQty" label="变动" width="65" />
            <el-table-column prop="afterAvailable" label="余额" width="65" />
            <el-table-column prop="remark" label="备注" min-width="155" show-overflow-tooltip />
          </el-table>
        </div>
      </el-col>

      <el-col :xs="24" :lg="10">
        <div class="page-card">
          <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px">
            <div class="page-title" style="margin: 0">跨境 SKU 二级缓存主数据</div>
            <el-tag v-if="!canWriteInv" type="warning" size="small">只读角色禁止调价</el-tag>
          </div>
          <el-table :data="skus" stripe size="small">
            <el-table-column prop="skuCode" label="SKU" width="90" />
            <el-table-column prop="specName" label="规格" min-width="115" show-overflow-tooltip />
            <el-table-column prop="purchaseCostCny" label="成本¥" width="75" />
            <el-table-column prop="salePriceUsd" label="售价$" width="75" />
            <el-table-column label="调价" width="72">
              <template #default="{ row }">
                <el-button size="small" type="primary" link :disabled="!canWriteInv" @click="bumpPrice(row)">
                  +$1
                </el-button>
              </template>
            </el-table-column>
          </el-table>
          <div style="margin-top: 10px; font-size: 12px; color: #64748b">
            点击 <b>+$1</b> 执行「先更新 MySQL，再删除 Redis 缓存」链路（需 <code>inventory:write</code> 权限）。
          </div>
        </div>

        <div class="page-card">
          <div class="page-title" style="margin-bottom: 10px">第三方海外仓盘差模拟（日终平账演练）</div>
          <el-form :inline="true" size="small">
            <el-form-item label="美西仓 SKU-A01 实物数">
              <el-input-number v-model="mockWmsQty" :min="0" :max="500" style="width: 115px" />
            </el-form-item>
            <el-form-item>
              <el-button size="small" type="primary" plain @click="adjustMockWms">调整模拟 WMS 实物</el-button>
            </el-form-item>
          </el-form>
          <div v-if="reconResults.length" class="recon-list">
            <div v-for="(r, idx) in reconResults" :key="idx" class="recon-item">
              <span>[{{ r.warehouseCode }}] <b>{{ r.skuCode }}</b> · WMS={{ r.wmsPhysical }} · 差={{ r.diff }}</span>
              <el-tag size="small" :type="r.diff === 0 ? 'success' : 'warning'">{{ r.alert }}</el-tag>
            </div>
          </div>
        </div>
      </el-col>
    </el-row>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import http from '../api/http'
import { useUserStore } from '../stores/userStore'

const userStore = useUserStore()
const canWriteInv = computed(() => userStore.hasPermission('inventory:write'))

const stocks = ref<any[]>([])
const flows = ref<any[]>([])
const skus = ref<any[]>([])
const stressLoading = ref(false)
const reconLoading = ref(false)
const stressReport = ref<any>(null)
const reconResults = ref<any[]>([])
const mockWmsQty = ref(144)

function calcAvailPct(row: any) {
  const total = Math.max(1, Number(row.physicalStock || 0))
  return Math.min(100, Math.round((Number(row.availableStock || 0) * 100) / total))
}

async function loadAll() {
  const [st, fl, sk] = await Promise.all([
    http.get('/inventory/stocks'),
    http.get('/inventory/flows'),
    http.get('/inventory/skus')
  ])
  stocks.value = st
  flows.value = fl
  skus.value = sk
}

async function runLuaStress() {
  stressLoading.value = true
  try {
    stressReport.value = await http.post('/inventory/stress-test-lua?warehouseId=301&skuId=2002&skuCode=SKU-A02&initialStock=100&concurrentThreads=250')
    await loadAll()
  } finally {
    stressLoading.value = false
  }
}

async function adjustMockWms() {
  await http.post('/inventory/mock/adjust-wms-stock', {
    warehouseCode: 'US_WEST',
    skuCode: 'SKU-A01',
    physicalStock: mockWmsQty.value
  })
  ElMessage.info(`已将模拟海外仓 US_WEST / SKU-A01 实物调整为 ${mockWmsQty.value}，请点击上方【执行 WMS 实物日终对账】`)
}

async function runWmsReconcile() {
  reconLoading.value = true
  try {
    reconResults.value = await http.post('/inventory/reconcile')
    ElMessage.success('海外仓日终对账平账完成')
    await loadAll()
  } finally {
    reconLoading.value = false
  }
}

async function bumpPrice(row: any) {
  const next = Number(row.salePriceUsd) + 1
  await http.put(`/inventory/skus/${row.id}/pricing`, { salePriceUsd: next })
  ElMessage.success(`SKU ${row.skuCode} 售价已更新为 $${next.toFixed(2)}，Redis 缓存已同步失效`)
  await loadAll()
}

onMounted(loadAll)
</script>

<style scoped>
.arena-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-wrap: wrap;
  position: relative;
  z-index: 2;
}
.arena-badge {
  display: inline-block;
  font-size: 10.5px;
  font-weight: 700;
  letter-spacing: 1.2px;
  color: #38bdf8;
  margin-bottom: 6px;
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

.telemetry-strip {
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px solid rgba(148, 163, 184, 0.18);
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(145px, 1fr));
  gap: 12px;
  position: relative;
  z-index: 2;
}
.tele-item {
  background: rgba(15, 23, 42, 0.55);
  border: 1px solid rgba(148, 163, 184, 0.16);
  border-radius: 10px;
  padding: 10px 12px;
}
.tele-lbl {
  font-size: 11px;
  color: #94a3b8;
}
.tele-val {
  font-size: 16px;
  font-weight: 800;
  color: #f8fafc;
  margin-top: 4px;
}
.recon-list {
  margin-top: 10px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}
.recon-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 12px;
  padding: 6px 10px;
  border-radius: 8px;
  background: #f8fafc;
}
</style>
