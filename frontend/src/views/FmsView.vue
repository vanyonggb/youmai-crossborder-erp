<template>
  <div>
    <div class="page-hero">
      <div class="hero-row">
        <div>
          <h2 class="h-title">跨境多币种财务对账与单笔毛利核算</h2>
          <p class="h-desc">
            全链路 BigDecimal 精准核算 · (order_no, fee_type) 联合唯一索引防重试重入账 · 异常运费自动标红 DIFF_RED
          </p>
        </div>
        <el-space wrap>
          <el-tag v-if="!canReconcile" type="warning" effect="dark">需 ADMIN / FINANCE 角色执行对账</el-tag>
          <el-button type="primary" :disabled="!canReconcile" :loading="reconLoading" @click="runReconcile(false)">
            执行每日财务对账（重复点测幂等）
          </el-button>
          <el-button class="ghost-btn" :disabled="!canReconcile" :loading="reconLoading" @click="runReconcile(true)">
            模拟海外仓异常高额运费
          </el-button>
          <el-button class="ghost-btn" @click="exportProfitsCsv">导出 CSV 对账单</el-button>
        </el-space>
      </div>

      <!-- Executive Financial Totals Ribbon -->
      <div class="fin-strip">
        <div class="fin-item">
          <div class="fin-lbl">授权订单总回款 (CNY)</div>
          <div class="fin-val tabular-nums">¥{{ totals.revenue.toFixed(2) }}</div>
        </div>
        <div class="fin-item">
          <div class="fin-lbl">采购成本合计</div>
          <div class="fin-val tabular-nums">¥{{ totals.cost.toFixed(2) }}</div>
        </div>
        <div class="fin-item">
          <div class="fin-lbl">平台佣金与手续费</div>
          <div class="fin-val tabular-nums">¥{{ totals.plat.toFixed(2) }}</div>
        </div>
        <div class="fin-item">
          <div class="fin-lbl">海外仓尾程运费</div>
          <div class="fin-val tabular-nums" style="color: #fbbf24">¥{{ totals.wms.toFixed(2) }}</div>
        </div>
        <div class="fin-item">
          <div class="fin-lbl">合计单笔净毛利</div>
          <div class="fin-val tabular-nums" style="color: #34d399">¥{{ totals.gp.toFixed(2) }}</div>
        </div>
      </div>
    </div>

    <el-alert
      v-if="lastRecon"
      type="success"
      show-icon
      style="margin-bottom: 16px; border-radius: 10px"
      :title="`本次财务对账完成：核对已发货订单 ${lastRecon.ordersChecked} 笔 | 新入账费用明细 ${lastRecon.newlyInsertedFees} 条 | 联合唯一键幂等拦截重复入账 ${lastRecon.duplicateBlockedFees} 条`"
    />

    <div class="page-card">
      <div style="margin-bottom: 14px; display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 10px">
        <el-radio-group v-model="statusFilter" size="small" @change="loadProfits">
          <el-radio-button value="ALL">全部已核算订单</el-radio-button>
          <el-radio-button value="DIFF_RED">仅标红异常单 (DIFF_RED)</el-radio-button>
          <el-radio-button value="NORMAL">仅对账一致</el-radio-button>
        </el-radio-group>
        <span style="font-size: 12px; color: #64748b">数据边界：{{ userStore.shopScopeText }}</span>
      </div>

      <el-table :data="profits" stripe size="small">
        <el-table-column prop="orderNo" label="ERP 订单号" min-width="150" />
        <el-table-column label="平台 / 店铺" width="115">
          <template #default="{ row }">
            <el-tag size="small" effect="light">{{ row.platform }} #{{ row.shopId }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="revenueCny" label="回款(¥)" width="95" />
        <el-table-column prop="purchaseCostCny" label="采购(¥)" width="85" />
        <el-table-column prop="platformFeeCny" label="佣金(¥)" width="85" />
        <el-table-column prop="wmsFeeCny" label="海外仓费(¥)" width="95" />
        <el-table-column label="单笔毛利" width="105">
          <template #default="{ row }">
            <span class="tabular-nums" :style="{ fontWeight: 800, color: Number(row.grossProfitCny) < 0 ? '#e11d48' : '#059669' }">
              ¥{{ row.grossProfitCny }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="毛利率" width="80">
          <template #default="{ row }">{{ row.profitRate }}%</template>
        </el-table-column>
        <el-table-column label="对账状态 / 异常说明" min-width="210">
          <template #default="{ row }">
            <el-tag :type="row.reconcileStatus === 'DIFF_RED' ? 'danger' : 'success'" size="small" effect="light">
              {{ row.reconcileStatus }}
            </el-tag>
            <div style="font-size: 11px; color: #64748b; margin-top: 3px">{{ row.diffRemark }}</div>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="85" fixed="right">
          <template #default="{ row }">
            <el-button size="small" type="primary" link @click="openFees(row.orderNo)">费用明细</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-drawer v-model="drawerVisible" :title="`多币种费用明细 — ${activeOrderNo}`" size="540px">
      <el-table :data="fees" stripe size="small">
        <el-table-column prop="feeType" label="费用类型" width="125" />
        <el-table-column label="原币金额" width="115">
          <template #default="{ row }">{{ row.origAmount }} {{ row.origCurrency }}</template>
        </el-table-column>
        <el-table-column prop="exchangeRate" label="汇率" width="75" />
        <el-table-column prop="cnyAmount" label="折合 CNY" width="95" />
        <el-table-column prop="sourceRefNo" label="外部账单号" min-width="150" />
      </el-table>
    </el-drawer>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import http from '../api/http'
import { useUserStore } from '../stores/userStore'

const userStore = useUserStore()
const canReconcile = computed(() => userStore.hasPermission('fms:reconcile'))

const profits = ref<any[]>([])
const statusFilter = ref('ALL')
const reconLoading = ref(false)
const lastRecon = ref<any>(null)
const drawerVisible = ref(false)
const activeOrderNo = ref('')
const fees = ref<any[]>([])

const totals = computed(() => {
  return profits.value.reduce(
    (acc, p) => {
      acc.revenue += Number(p.revenueCny || 0)
      acc.cost += Number(p.purchaseCostCny || 0)
      acc.plat += Number(p.platformFeeCny || 0)
      acc.wms += Number(p.wmsFeeCny || 0)
      acc.gp += Number(p.grossProfitCny || 0)
      return acc
    },
    { revenue: 0, cost: 0, plat: 0, wms: 0, gp: 0 }
  )
})

async function loadProfits() {
  profits.value = await http.get('/fms/profits', {
    params: { reconcileStatus: statusFilter.value }
  })
}

async function runReconcile(abnormal: boolean) {
  reconLoading.value = true
  try {
    lastRecon.value = await http.post(`/fms/reconcile?simulateAbnormalFreight=${abnormal}`)
    await loadProfits()
  } finally {
    reconLoading.value = false
  }
}

async function openFees(orderNo: string) {
  activeOrderNo.value = orderNo
  fees.value = await http.get(`/fms/orders/${orderNo}/fees`)
  drawerVisible.value = true
}

async function exportProfitsCsv() {
  const resp = await fetch('/api/bi/export/profits.csv', {
    headers: { Authorization: `Bearer ${userStore.token}` }
  })
  if (!resp.ok) {
    ElMessage.error('导出失败')
    return
  }
  const blob = await resp.blob()
  const a = document.createElement('a')
  a.href = URL.createObjectURL(blob)
  a.download = 'youmai-profit-reconcile.csv'
  a.click()
  URL.revokeObjectURL(a.href)
  ElMessage.success('已导出当前授权店铺的多币种财务毛利对账表')
}

onMounted(loadProfits)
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
.fin-strip {
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px solid rgba(148, 163, 184, 0.18);
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 10px;
  position: relative;
  z-index: 2;
}
@media (max-width: 980px) {
  .fin-strip {
    grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
  }
}
.fin-item {
  background: rgba(15, 23, 42, 0.55);
  border: 1px solid rgba(148, 163, 184, 0.16);
  border-radius: 10px;
  padding: 10px 12px;
}
.fin-lbl {
  font-size: 11px;
  color: #94a3b8;
}
.fin-val {
  font-size: 17px;
  font-weight: 800;
  color: #f8fafc;
  margin-top: 4px;
}
</style>
