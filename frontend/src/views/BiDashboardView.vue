<template>
  <div>
    <!-- Executive BI Hero -->
    <div class="page-hero">
      <div class="hero-row">
        <div>
          <div class="bi-eyebrow">CROSS-BORDER EXECUTIVE BI · ECHARTS ANALYTICS</div>
          <h2 class="h-title">跨境经营多维 BI 决策大屏</h2>
          <p class="h-desc">
            实时聚合当前授权店铺（{{ userStore.shopScopeText }}）的多平台营收毛利、全链路成本结构、售后损耗与海外仓断货预警
          </p>
        </div>
        <el-space wrap>
          <el-button type="primary" @click="exportCsv('/api/bi/export/profits.csv', 'youmai-profit-reconcile.csv')">
            导出毛利对账表 (CSV)
          </el-button>
          <el-button class="ghost-btn" @click="exportCsv('/api/bi/export/replenishment.csv', 'youmai-replenishment-plan.csv')">
            导出补货计划表 (CSV)
          </el-button>
        </el-space>
      </div>

      <div class="bi-kpi-strip">
        <div class="bk-item">
          <div class="bk-lbl">授权总回款 GMV (CNY)</div>
          <div class="bk-val tabular-nums">¥{{ Number(data.totalRevenueCny || 0).toFixed(2) }}</div>
        </div>
        <div class="bk-item">
          <div class="bk-lbl">合计净毛利 / 综合毛利率</div>
          <div class="bk-val tabular-nums" style="color: #34d399">
            ¥{{ Number(data.totalGrossProfitCny || 0).toFixed(2) }}
            <span class="bk-sub">({{ data.avgProfitMarginPct ?? 0 }}%)</span>
          </div>
        </div>
        <div class="bk-item">
          <div class="bk-lbl">售后 RMA 单数 / 潜在退款额</div>
          <div class="bk-val tabular-nums" style="color: #fb7185">
            {{ data.rmaCount ?? 0 }} 笔
            <span class="bk-sub">(¥{{ Number(data.rmaExposureCny || 0).toFixed(0) }})</span>
          </div>
        </div>
        <div class="bk-item">
          <div class="bk-lbl">海外仓断货预警 SKU</div>
          <div class="bk-val tabular-nums">
            <span style="color: #f43f5e">{{ data.redStockoutCount ?? 0 }} 红</span> /
            <span style="color: #fbbf24">{{ data.yellowStockoutCount ?? 0 }} 黄</span>
          </div>
        </div>
      </div>
    </div>

    <!-- Row 1: Platform GMV vs Profit + Cost Breakdown Donut -->
    <el-row :gutter="18">
      <el-col :xs="24" :lg="13">
        <div class="page-card">
          <div class="page-title">多平台营收与净毛利对比 (CNY)</div>
          <div class="page-subtitle" style="margin-bottom: 12px">Amazon US · TikTok Shop US · Shopee SG 渠道盈利能力拆解</div>
          <div ref="platformChartRef" class="chart-box"></div>
        </div>
      </el-col>
      <el-col :xs="24" :lg="11">
        <div class="page-card">
          <div class="page-title">跨境全链路成本与利润拆解</div>
          <div class="page-subtitle" style="margin-bottom: 12px">国内采购 vs 平台佣金 vs 海外仓尾程 vs 售后损耗 vs 净毛利</div>
          <div ref="costChartRef" class="chart-box"></div>
        </div>
      </el-col>
    </el-row>

    <!-- Row 2: Overseas Warehouse DOS Health Chart -->
    <div class="page-card">
      <div style="display: flex; justify-content: space-between; align-items: center; margin-bottom: 12px; flex-wrap: wrap; gap: 8px">
        <div>
          <div class="page-title">各海外仓 SKU 可售天数（DOS）与在途覆盖预警图</div>
          <div class="page-subtitle">红色：可用可售 &lt; 12天（急需空运补货）· 黄色：含在途低于安全备货周期 · 绿色：库存健康</div>
        </div>
        <el-button size="small" type="primary" plain @click="router.push('/replenishment')">前往智能补货中心 →</el-button>
      </div>
      <div ref="dosChartRef" class="chart-box-wide"></div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import * as echarts from 'echarts'
import { ElMessage } from 'element-plus'
import http from '../api/http'
import { useUserStore } from '../stores/userStore'

const router = useRouter()
const userStore = useUserStore()
const data = ref<Record<string, any>>({})

const platformChartRef = ref<HTMLElement | null>(null)
const costChartRef = ref<HTMLElement | null>(null)
const dosChartRef = ref<HTMLElement | null>(null)

let c1: echarts.ECharts | null = null
let c2: echarts.ECharts | null = null
let c3: echarts.ECharts | null = null

function handleResize() {
  c1?.resize()
  c2?.resize()
  c3?.resize()
}

function renderCharts() {
  const platList: any[] = data.value.platformSeries || []
  const costList: any[] = data.value.costBreakdown || []
  const dosList: any[] = data.value.warehouseDos || []

  if (platformChartRef.value) {
    c1?.dispose()
    c1 = echarts.init(platformChartRef.value)
    c1.setOption({
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      legend: { top: 0, right: 8 },
      grid: { left: 48, right: 20, top: 38, bottom: 30 },
      xAxis: { type: 'category', data: platList.map((i) => i.platform) },
      yAxis: { type: 'value', name: 'CNY' },
      series: [
        {
          name: '回款 GMV',
          type: 'bar',
          barMaxWidth: 34,
          itemStyle: { borderRadius: [6, 6, 0, 0], color: '#4f46e5' },
          data: platList.map((i) => Number(i.revenueCny || 0))
        },
        {
          name: '净毛利',
          type: 'bar',
          barMaxWidth: 34,
          itemStyle: { borderRadius: [6, 6, 0, 0], color: '#10b981' },
          data: platList.map((i) => Number(i.grossProfitCny || 0))
        }
      ]
    })
  }

  if (costChartRef.value) {
    c2?.dispose()
    c2 = echarts.init(costChartRef.value)
    c2.setOption({
      tooltip: { trigger: 'item', formatter: '{b}: ¥{c} ({d}%)' },
      legend: { bottom: 0, textStyle: { fontSize: 11.5 } },
      color: ['#4f46e5', '#f59e0b', '#0ea5e9', '#f43f5e', '#10b981'],
      series: [
        {
          type: 'pie',
          radius: ['46%', '72%'],
          center: ['50%', '44%'],
          itemStyle: { borderRadius: 6, borderColor: '#fff', borderWidth: 2 },
          label: { show: false },
          data: costList.filter((i) => Number(i.value) > 0)
        }
      ]
    })
  }

  if (dosChartRef.value) {
    c3?.dispose()
    c3 = echarts.init(dosChartRef.value)
    c3.setOption({
      tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
      legend: { top: 0, right: 10 },
      grid: { left: 130, right: 32, top: 36, bottom: 26 },
      xAxis: { type: 'value', name: '天 (DOS)' },
      yAxis: { type: 'category', data: dosList.map((d) => `${d.warehouseCode} · ${d.skuCode}`) },
      series: [
        {
          name: '当前可用可售天数',
          type: 'bar',
          barMaxWidth: 16,
          data: dosList.map((d) => ({
            value: Number(d.availableDos || 0),
            itemStyle: {
              borderRadius: [0, 6, 6, 0],
              color: d.riskLevel === 'RED_AIR' ? '#f43f5e' : d.riskLevel === 'YELLOW_SEA' ? '#f59e0b' : '#10b981'
            }
          }))
        },
        {
          name: '含头程在途可售天数',
          type: 'bar',
          barMaxWidth: 16,
          itemStyle: { borderRadius: [0, 6, 6, 0], color: '#818cf8' },
          data: dosList.map((d) => Number(d.totalDos || 0))
        }
      ]
    })
  }
}

async function exportCsv(url: string, filename: string) {
  try {
    const resp = await fetch(url, {
      headers: { Authorization: `Bearer ${userStore.token}` }
    })
    if (!resp.ok) throw new Error('导出失败')
    const blob = await resp.blob()
    const a = document.createElement('a')
    a.href = URL.createObjectURL(blob)
    a.download = filename
    a.click()
    URL.revokeObjectURL(a.href)
    ElMessage.success(`已成功导出报表：${filename}`)
  } catch (e: any) {
    ElMessage.error(e.message || '报表导出失败')
  }
}

onMounted(async () => {
  data.value = await http.get('/bi/analytics')
  await nextTick()
  renderCharts()
  window.addEventListener('resize', handleResize)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', handleResize)
  c1?.dispose()
  c2?.dispose()
  c3?.dispose()
})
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
.bi-eyebrow {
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
.bi-kpi-strip {
  margin-top: 18px;
  padding-top: 14px;
  border-top: 1px solid rgba(148, 163, 184, 0.18);
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(190px, 1fr));
  gap: 12px;
  position: relative;
  z-index: 2;
}
.bk-item {
  background: rgba(15, 23, 42, 0.55);
  border: 1px solid rgba(148, 163, 184, 0.16);
  border-radius: 10px;
  padding: 11px 14px;
}
.bk-lbl {
  font-size: 11.5px;
  color: #94a3b8;
}
.bk-val {
  font-size: 20px;
  font-weight: 800;
  color: #f8fafc;
  margin-top: 4px;
}
.bk-sub {
  font-size: 12px;
  font-weight: 600;
  color: #cbd5e1;
}
.chart-box {
  width: 100%;
  height: 290px;
}
.chart-box-wide {
  width: 100%;
  height: 270px;
}
</style>
