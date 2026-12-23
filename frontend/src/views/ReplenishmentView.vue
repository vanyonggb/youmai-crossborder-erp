<template>
  <div>
    <div class="page-hero">
      <div class="hero-row">
        <div>
          <div class="eyebrow">SMART REPLENISHMENT & STOCKOUT PREVENTION ENGINE</div>
          <h2 class="h-title">智能补货预测与断货风险预警</h2>
          <p class="h-desc">
            综合海外仓可用库存 + 头程在途库存 + 加权日均销量(ADS) + 工厂交期 + 海/空运头程时效，自动测算可售天数(DOS)并支持一键转采购单
          </p>
        </div>
        <el-space>
          <el-select v-model="whFilter" placeholder="全部海外仓" size="default" style="width: 165px" @change="load">
            <el-option value="ALL" label="全部海外仓" />
            <el-option value="US_WEST" label="US_WEST 美西仓" />
            <el-option value="SEA_SG" label="SEA_SG 新加坡仓" />
          </el-select>
          <el-button class="ghost-btn" @click="router.push('/ai')">在 AI 助手中语音/提问查补货</el-button>
        </el-space>
      </div>

      <div class="stat-strip">
        <div class="st-box">
          <div class="st-lbl">红色断货急补 (建议空派)</div>
          <div class="st-num tabular-nums" style="color: #fb7185">{{ redCount }} SKU</div>
        </div>
        <div class="st-box">
          <div class="st-lbl">黄色预警补货 (建议海运)</div>
          <div class="st-num tabular-nums" style="color: #fbbf24">{{ yellowCount }} SKU</div>
        </div>
        <div class="st-box">
          <div class="st-lbl">头程在途总库存</div>
          <div class="st-num tabular-nums" style="color: #38bdf8">{{ totalInTransit }} 件</div>
        </div>
        <div class="st-box">
          <div class="st-lbl">建议采购总件数</div>
          <div class="st-num tabular-nums" style="color: #34d399">{{ totalSuggested }} 件</div>
        </div>
      </div>
    </div>

    <div class="page-card">
      <el-table :data="plans" stripe size="small">
        <el-table-column label="海外仓 / SKU" min-width="175">
          <template #default="{ row }">
            <el-tag size="small" :type="row.warehouseCode === 'US_WEST' ? 'primary' : 'success'" effect="light">
              {{ row.warehouseCode }}
            </el-tag>
            <b style="margin-left: 6px">{{ row.skuCode }}</b>
            <div style="font-size: 11px; color: #64748b; margin-top: 2px">{{ row.specName }}</div>
          </template>
        </el-table-column>
        <el-table-column label="可用 / 在途 / 残次" width="145">
          <template #default="{ row }">
            <div class="tabular-nums">
              <b style="color: #059669">{{ row.availableStock }}</b> /
              <span style="color: #4f46e5">{{ row.inTransitStock }} 在途</span>
            </div>
            <div style="font-size: 11px; color: #94a3b8">残次隔离: {{ row.defectiveStock }} 件</div>
          </template>
        </el-table-column>
        <el-table-column label="日均销量 (ADS)" width="110">
          <template #default="{ row }">
            <span class="tabular-nums"><b>{{ row.avgDailySales }}</b> 件/天</span>
          </template>
        </el-table-column>
        <el-table-column label="可售天数 (可用 / 含在途)" min-width="165">
          <template #default="{ row }">
            <div style="display: flex; justify-content: space-between; font-size: 12px; margin-bottom: 4px">
              <b>{{ row.availableDos }} 天</b>
              <span style="color: #64748b">含在途 {{ row.totalDos }} 天</span>
            </div>
            <el-progress
              :percentage="Math.min(100, Math.round((row.availableDos / 45) * 100))"
              :stroke-width="6"
              :show-text="false"
              :color="row.riskLevel === 'RED_AIR' ? '#f43f5e' : row.riskLevel === 'YELLOW_SEA' ? '#f59e0b' : '#10b981'"
            />
          </template>
        </el-table-column>
        <el-table-column label="风险等级与建议方式" min-width="190">
          <template #default="{ row }">
            <el-tag :type="riskTag(row.riskLevel)" size="small" effect="light">{{ row.riskLabel }}</el-tag>
            <div v-if="row.suggestedQty > 0" style="font-size: 11px; color: #475569; margin-top: 3px">
              海运约 ¥{{ row.estSeaFreightCny }} ({{ row.seaTransitDays }}天) · 空派约 ¥{{ row.estAirFreightCny }} ({{ row.airTransitDays }}天)
            </div>
          </template>
        </el-table-column>
        <el-table-column label="建议补货量" width="100" align="center">
          <template #default="{ row }">
            <span class="tabular-nums" :style="{ fontWeight: 800, color: row.suggestedQty > 0 ? '#4f46e5' : '#94a3b8' }">
              {{ row.suggestedQty > 0 ? row.suggestedQty + ' 件' : '-' }}
            </span>
          </template>
        </el-table-column>
        <el-table-column label="快速动作" width="145" fixed="right">
          <template #default="{ row }">
            <el-button
              v-if="row.suggestedQty > 0"
              size="small"
              type="primary"
              :disabled="!canManage"
              @click="convertToPo(row)"
            >
              一键转采购单
            </el-button>
            <span v-else style="font-size: 12px; color: #10b981">无需补货</span>
          </template>
        </el-table-column>
      </el-table>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage } from 'element-plus'
import http from '../api/http'
import { useUserStore } from '../stores/userStore'

const router = useRouter()
const userStore = useUserStore()
const canManage = computed(() => userStore.hasPermission('scm:manage'))

const whFilter = ref('ALL')
const plans = ref<any[]>([])

const redCount = computed(() => plans.value.filter((p) => p.riskLevel === 'RED_AIR').length)
const yellowCount = computed(() => plans.value.filter((p) => p.riskLevel === 'YELLOW_SEA').length)
const totalInTransit = computed(() => plans.value.reduce((s, p) => s + Number(p.inTransitStock || 0), 0))
const totalSuggested = computed(() => plans.value.reduce((s, p) => s + Number(p.suggestedQty || 0), 0))

function riskTag(level: string) {
  if (level === 'RED_AIR') return 'danger'
  if (level === 'YELLOW_SEA') return 'warning'
  if (level === 'OVERSTOCK') return 'info'
  return 'success'
}

async function load() {
  plans.value = await http.get('/scm/replenishment', {
    params: whFilter.value && whFilter.value !== 'ALL' ? { warehouseCode: whFilter.value } : {}
  })
}

async function convertToPo(row: any) {
  const po = await http.post('/scm/replenishment/to-po', {
    warehouseCode: row.warehouseCode,
    skuCode: row.skuCode,
    suggestedQty: row.suggestedQty
  })
  ElMessage.success(`已一键生成采购单 ${po.poNo}（${row.skuCode} × ${po.qty}件），可在【采购与头程入库】中审批收货`)
}

onMounted(load)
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
.ghost-btn {
  background: rgba(255, 255, 255, 0.08);
  border: 1px solid rgba(255, 255, 255, 0.24);
  color: #f8fafc;
}
.stat-strip {
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px solid rgba(148, 163, 184, 0.18);
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(170px, 1fr));
  gap: 12px;
  position: relative;
  z-index: 2;
}
.st-box {
  background: rgba(15, 23, 42, 0.55);
  border: 1px solid rgba(148, 163, 184, 0.16);
  border-radius: 10px;
  padding: 10px 14px;
}
.st-lbl {
  font-size: 11.5px;
  color: #94a3b8;
}
.st-num {
  font-size: 20px;
  font-weight: 800;
  color: #f8fafc;
  margin-top: 4px;
}
</style>
