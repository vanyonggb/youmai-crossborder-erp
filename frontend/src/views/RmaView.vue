<template>
  <div>
    <div class="page-hero">
      <div class="hero-row">
        <div>
          <div class="eyebrow">CROSS-BORDER RMA & OVERSEAS WMS QC DISPOSITION</div>
          <h2 class="h-title">跨境售后退货（RMA）与海外仓质检中心</h2>
          <p class="h-desc">
            闭环 COLA 状态机 AFTER_SALE 节点 · Amazon 48h 响应倒计时预警 · 海外仓良品原子重上架 / 残次品隔离报废 · 审批退款财务红冲重算毛利
          </p>
        </div>
        <el-space>
          <el-tag v-if="!canManage" type="warning" effect="dark">当前角色仅只读查看售后单</el-tag>
          <el-button type="primary" :disabled="!canManage" @click="createDialog = true">＋ 发起跨境售后退货 (RMA)</el-button>
        </el-space>
      </div>
    </div>

    <div class="page-card">
      <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 14px; flex-wrap: wrap; gap: 10px">
        <el-radio-group v-model="statusFilter" size="small" @change="loadRmas">
          <el-radio-button value="ALL">全部售后单</el-radio-button>
          <el-radio-button value="RETURNING">退回海外仓中</el-radio-button>
          <el-radio-button value="QC_GOOD_RESTOCKED">良品已上架</el-radio-button>
          <el-radio-button value="QC_DEFECTIVE_SCRAPPED">残次隔离</el-radio-button>
          <el-radio-button value="REFUNDED">已退款红冲</el-radio-button>
        </el-radio-group>
        <span style="font-size: 12px; color: #64748b">权限范围：{{ userStore.shopScopeText }}</span>
      </div>

      <el-table :data="rmas" stripe size="small">
        <el-table-column label="RMA 单号 / 原订单" min-width="175">
          <template #default="{ row }">
            <div style="font-weight: 700; color: #0f172a">{{ row.rmaNo }}</div>
            <div style="font-size: 11.5px; color: #64748b">原单：{{ row.orderNo }}</div>
          </template>
        </el-table-column>
        <el-table-column label="平台 / 店铺 / SKU" width="155">
          <template #default="{ row }">
            <el-tag size="small" effect="light">{{ row.platform }} #{{ row.shopId }}</el-tag>
            <div style="font-size: 12px; margin-top: 3px">{{ row.skuCode }} × {{ row.qty }}</div>
          </template>
        </el-table-column>
        <el-table-column label="售后原因 & 平台红线倒计时" min-width="225">
          <template #default="{ row }">
            <div style="font-size: 12px; color: #334155">{{ row.reason }}</div>
            <div v-if="row.rmaStatus !== 'REFUNDED'" style="margin-top: 4px">
              <el-tag size="small" :type="row.platform === 'AMAZON' ? 'danger' : 'warning'" effect="plain">
                截止(UTC): {{ row.deadlineUtc }} ({{ row.platform === 'AMAZON' ? '48h防自动退款' : '72h处理' }})
              </el-tag>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="海外仓质检 / 状态" width="160">
          <template #default="{ row }">
            <el-tag :type="statusTag(row.rmaStatus)" size="small" effect="light">{{ row.rmaStatus }}</el-tag>
            <div style="font-size: 11px; color: #64748b; margin-top: 3px">质检结果：<b>{{ row.qcResult }}</b></div>
          </template>
        </el-table-column>
        <el-table-column label="退款金额 / 财务红冲" width="145">
          <template #default="{ row }">
            <div class="tabular-nums" style="font-weight: 700; color: #e11d48">
              -{{ row.refundOrigAmount }} {{ row.refundCurrency }}
            </div>
            <div style="font-size: 11px; color: #64748b">
              折合 -¥{{ row.refundCnyAmount }} · {{ row.financeSynced === 1 ? '已红冲' : '待红冲' }}
            </div>
          </template>
        </el-table-column>
        <el-table-column label="售后与质检操作" width="250" fixed="right">
          <template #default="{ row }">
            <el-space wrap :size="6">
              <el-button
                v-if="row.qcResult === 'WAIT_QC'"
                size="small"
                type="success"
                plain
                :disabled="!canManage"
                @click="inspect(row.id, 'GOOD')"
              >
                质检良品重上架
              </el-button>
              <el-button
                v-if="row.qcResult === 'WAIT_QC'"
                size="small"
                type="warning"
                plain
                :disabled="!canManage"
                @click="inspect(row.id, 'DEFECTIVE')"
              >
                判定残次报废
              </el-button>
              <el-button
                v-if="row.financeSynced !== 1"
                size="small"
                type="danger"
                :disabled="!canManage"
                @click="approveRefund(row.id)"
              >
                审批退款红冲
              </el-button>
              <el-tag v-else size="small" type="success">售后闭环完成</el-tag>
            </el-space>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <el-dialog v-model="createDialog" title="发起跨境售后退货申请 (RMA)" width="500px">
      <el-form :model="form" label-width="95px">
        <el-form-item label="原 ERP 单号">
          <el-input v-model="form.orderNo" placeholder="如 YM202612200001" />
        </el-form-item>
        <el-form-item label="售后类型">
          <el-select v-model="form.rmaType" style="width: 100%">
            <el-option value="RETURN_REFUND" label="退货回海外仓并退款 (RETURN_REFUND)" />
            <el-option value="REFUND_ONLY" label="仅退款不退货 (REFUND_ONLY)" />
          </el-select>
        </el-form-item>
        <el-form-item label="退款原币金额">
          <el-input-number v-model="form.refundOrigAmount" :min="1" :precision="2" />
        </el-form-item>
        <el-form-item label="买家退货原因">
          <el-input v-model="form.reason" type="textarea" :rows="3" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createDialog = false">取消</el-button>
        <el-button type="primary" @click="submitCreate">确认发起并推进状态机</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import http from '../api/http'
import { useUserStore } from '../stores/userStore'

const userStore = useUserStore()
const canManage = computed(() => userStore.hasPermission('rma:manage'))

const statusFilter = ref('ALL')
const rmas = ref<any[]>([])
const createDialog = ref(false)
const form = reactive({
  orderNo: 'YM202612200001',
  rmaType: 'RETURN_REFUND',
  refundOrigAmount: 34.99,
  reason: '买家误拍规格，申请退回美西海外仓重新质检'
})

function statusTag(s: string) {
  if (s === 'QC_GOOD_RESTOCKED' || s === 'REFUNDED') return 'success'
  if (s === 'QC_DEFECTIVE_SCRAPPED') return 'danger'
  return 'warning'
}

async function loadRmas() {
  rmas.value = await http.get('/rma/orders', { params: { status: statusFilter.value } })
}

async function submitCreate() {
  const res = await http.post('/rma/orders', form)
  ElMessage.success(`售后单 ${res.rmaNo} 已创建，原订单已通过 COLA 状态机切换至 AFTER_SALE`)
  createDialog.value = false
  await loadRmas()
}

async function inspect(id: number, qcResult: 'GOOD' | 'DEFECTIVE') {
  await http.post(`/rma/orders/${id}/inspect?qcResult=${qcResult}`)
  ElMessage.success(
    qcResult === 'GOOD'
      ? '海外仓质检判定【良品】，已原子回增海外仓可用库存并刷新 Redis！'
      : '海外仓质检判定【残次品】，已转入残次隔离仓不回流可售池！'
  )
  await loadRmas()
}

async function approveRefund(id: number) {
  const res = await http.post(`/rma/orders/${id}/refund`)
  const gp = res.updatedProfit?.grossProfitCny ?? '-'
  ElMessage.warning(`退款审批完成！财务已写入负向 REFUND 红冲流水，该单重算后净毛利为 ¥${gp}`)
  await loadRmas()
}

onMounted(loadRmas)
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
.eyebrow {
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
</style>
