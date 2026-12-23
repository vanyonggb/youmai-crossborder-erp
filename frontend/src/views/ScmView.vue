<template>
  <div>
    <div class="page-hero">
      <div class="hero-row">
        <div>
          <div class="eyebrow">UPSTREAM SUPPLY CHAIN & HEAD-MILE LOGISTICS</div>
          <h2 class="h-title">供应链采购（PO）与头程海空运备货入库</h2>
          <p class="h-desc">
            打通「国内工厂采购 → 移动加权平均成本 → 箱规体积重计费 & 一次性头程清关 → 海外仓分布式锁签收入库」上游全闭环
          </p>
        </div>
        <el-space wrap>
          <el-tag v-if="!canManage" type="warning" effect="dark">仅 ADMIN / OPS 可发起采购与头程</el-tag>
          <el-button type="primary" :disabled="!canManage" @click="shipDialog = true">＋ 新建头程备货发货单</el-button>
          <el-button class="ghost-btn" :disabled="!canManage" @click="poDialog = true">＋ 新建国内采购单 (PO)</el-button>
        </el-space>
      </div>
    </div>

    <div class="page-card">
      <el-tabs v-model="tab">
        <!-- Tab 1: 头程物流备货单 -->
        <el-tab-pane label="① 头程海空运备货单（清关与海外仓签收）" name="head">
          <el-table :data="shipments" stripe size="small">
            <el-table-column label="头程单号 / 物流渠道" min-width="185">
              <template #default="{ row }">
                <div style="font-weight: 700; color: #0f172a">{{ row.shipment.shipmentNo }}</div>
                <div style="font-size: 11.5px; color: #64748b">
                  <el-tag size="small" :type="row.shipment.transportMode === 'AIR' ? 'danger' : 'primary'" effect="light">
                    {{ row.shipment.transportMode === 'AIR' ? '空派' : '海派' }}
                  </el-tag>
                  {{ row.shipment.carrierName }}
                </div>
              </template>
            </el-table-column>
            <el-table-column label="目的海外仓 / 明细" min-width="150">
              <template #default="{ row }">
                <el-tag size="small" type="success" effect="plain">{{ row.shipment.targetWarehouseCode }}</el-tag>
                <div v-for="it in row.items" :key="it.id" style="font-size: 12px; margin-top: 3px">
                  {{ it.skuCode }} × <b>{{ it.qty }}</b> (单件头程 ¥{{ it.allocatedFreightPerUnitCny }})
                </div>
              </template>
            </el-table-column>
            <el-table-column label="实重 vs 体积重 (抛比/6000)" min-width="175">
              <template #default="{ row }">
                <div class="tabular-nums" style="font-size: 12px">
                  实重 {{ row.shipment.actualWeightKg }}kg / 体积重 {{ row.shipment.volumetricWeightKg }}kg
                </div>
                <div style="font-size: 11.5px; color: #4f46e5; font-weight: 600">
                  计费重 {{ row.shipment.chargeableWeightKg }}kg · 总运费 ¥{{ row.shipment.totalFreightCny }}
                </div>
              </template>
            </el-table-column>
            <el-table-column label="一次性头程清关 / 状态" width="165">
              <template #default="{ row }">
                <el-tag :type="shipStatusTag(row.shipment.shipmentStatus)" size="small" effect="light">
                  {{ row.shipment.shipmentStatus }}
                </el-tag>
                <div style="font-size: 11px; color: #64748b; margin-top: 3px">
                  HS {{ row.shipment.hsCode }} · 清关 {{ row.shipment.customsStatus }}
                </div>
              </template>
            </el-table-column>
            <el-table-column label="头程节点操作" width="215" fixed="right">
              <template #default="{ row }">
                <el-space>
                  <el-button
                    v-if="['PACKING', 'CUSTOMS_CLEARANCE'].includes(row.shipment.shipmentStatus)"
                    size="small"
                    type="primary"
                    plain
                    :disabled="!canManage"
                    @click="advanceShipment(row.shipment.id)"
                  >
                    {{ row.shipment.shipmentStatus === 'PACKING' ? '提交报关清关' : '清关放行发运' }}
                  </el-button>
                  <el-button
                    v-if="row.shipment.shipmentStatus !== 'RECEIVED'"
                    size="small"
                    type="success"
                    :disabled="!canManage"
                    @click="receiveShipment(row.shipment.id)"
                  >
                    海外仓签收入库
                  </el-button>
                  <el-tag v-else size="small" type="success">已入海外仓池</el-tag>
                </el-space>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- Tab 2: 国内采购单 PO -->
        <el-tab-pane label="② 国内采购单 PO（移动加权成本联动）" name="po">
          <el-table :data="pos" stripe size="small">
            <el-table-column prop="poNo" label="采购单号" width="155" />
            <el-table-column prop="supplierName" label="源头供应商" min-width="200" show-overflow-tooltip />
            <el-table-column label="SKU / 数量" width="130">
              <template #default="{ row }">
                <b>{{ row.skuCode }}</b> × {{ row.qty }}
              </template>
            </el-table-column>
            <el-table-column label="采购单价 / 总额 (CNY)" width="170">
              <template #default="{ row }">
                <span class="tabular-nums">¥{{ row.unitCostCny }} / <b>¥{{ row.totalAmountCny }}</b></span>
              </template>
            </el-table-column>
            <el-table-column prop="targetWarehouseCode" label="备货目标仓" width="100" />
            <el-table-column label="采购状态" width="110">
              <template #default="{ row }">
                <el-tag :type="row.poStatus === 'RECEIVED' ? 'success' : row.poStatus === 'APPROVED' ? 'warning' : 'info'" size="small">
                  {{ row.poStatus }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="170" fixed="right">
              <template #default="{ row }">
                <el-button v-if="row.poStatus === 'DRAFT'" size="small" type="primary" :disabled="!canManage" @click="approvePo(row.id)">
                  审批下单
                </el-button>
                <el-button v-if="row.poStatus === 'APPROVED'" size="small" type="success" :disabled="!canManage" @click="receivePo(row.id)">
                  质检收货算成本
                </el-button>
                <span v-if="row.poStatus === 'RECEIVED'" style="font-size: 12px; color: #059669">已更新加权成本</span>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- Tab 3: 国内源头供应商 -->
        <el-tab-pane label="③ 认证源头工厂与供应商" name="sup">
          <div class="sup-grid">
            <div v-for="s in suppliers" :key="s.id" class="sup-card">
              <div class="sup-head">
                <el-tag size="small" effect="light">{{ s.supplierCode }}</el-tag>
                <span class="sup-rate">★ {{ s.rating }}</span>
              </div>
              <div class="sup-name">{{ s.supplierName }}</div>
              <div class="sup-meta">产地：{{ s.city }} · 交期：<b>{{ s.leadTimeDays }} 天</b></div>
              <div class="sup-meta">结算：{{ s.paymentTerms }} · 联系人：{{ s.contactName }} ({{ s.contactPhone }})</div>
            </div>
          </div>
        </el-tab-pane>
      </el-tabs>
    </div>

    <!-- Create Head-Mile Shipment Modal with Live Volumetric Calculator -->
    <el-dialog v-model="shipDialog" title="新建头程海空运备货发货单（自动计算抛重/实重）" width="580px">
      <el-form :model="shipForm" label-width="105px" size="default">
        <el-form-item label="目标海外仓">
          <el-select v-model="shipForm.warehouseId" style="width: 100%">
            <el-option :value="301" label="US_WEST · 美西洛杉矶海外仓（谷仓合作）" />
            <el-option :value="302" label="SEA_SG · 新加坡樟宜海外仓（极兔合作）" />
          </el-select>
        </el-form-item>
        <el-form-item label="头程运输方式">
          <el-radio-group v-model="shipForm.transportMode">
            <el-radio-button value="SEA">美森海派 (低运费 · 10~20天)</el-radio-button>
            <el-radio-button value="AIR">国际空派专线 (防断货急补 · 4~7天)</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="备货 SKU / 数量">
          <el-space>
            <el-select v-model="shipForm.skuCode" style="width: 170px">
              <el-option value="SKU-A01" label="SKU-A01 无线充(黑)" />
              <el-option value="SKU-A02" label="SKU-A02 无线充(白)" />
              <el-option value="SKU-B01" label="SKU-B01 瑜伽垫" />
              <el-option value="SKU-C01" label="SKU-C01 宠物饮水机" />
            </el-select>
            <el-input-number v-model="shipForm.qty" :min="10" :step="10" style="width: 130px" />
            <span>件</span>
          </el-space>
        </el-form-item>
        <el-form-item label="箱数 / HS 编码">
          <el-space>
            <el-input-number v-model="shipForm.boxCount" :min="1" style="width: 110px" />
            <span>箱</span>
            <el-input v-model="shipForm.hsCode" style="width: 160px" placeholder="HS 编码" />
          </el-space>
        </el-form-item>
        <el-form-item label="单箱箱规 (cm)">
          <el-space>
            <el-input-number v-model="shipForm.boxLengthCm" :min="10" style="width: 105px" />
            <span>×</span>
            <el-input-number v-model="shipForm.boxWidthCm" :min="10" style="width: 105px" />
            <span>×</span>
            <el-input-number v-model="shipForm.boxHeightCm" :min="10" style="width: 105px" />
          </el-space>
        </el-form-item>
        <el-form-item label="总实重 (kg)">
          <el-input-number v-model="shipForm.actualWeightKg" :min="1" :precision="1" style="width: 160px" />
          <span style="margin-left: 12px; font-size: 12.5px; color: #4f46e5; font-weight: 600">
            实时体积重：{{ previewVolWeight }} kg → 计费重：{{ Math.max(shipForm.actualWeightKg, previewVolWeight).toFixed(2) }} kg
          </span>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="shipDialog = false">取消</el-button>
        <el-button type="primary" @click="submitHeadShipment">确认生成头程单并记入在途库存</el-button>
      </template>
    </el-dialog>

    <!-- Create PO Modal -->
    <el-dialog v-model="poDialog" title="新建国内供应链采购单 (PO)" width="500px">
      <el-form :model="poForm" label-width="95px">
        <el-form-item label="供应商">
          <el-select v-model="poForm.supplierId" style="width: 100%">
            <el-option v-for="s in suppliers" :key="s.id" :value="s.id" :label="s.supplierName" />
          </el-select>
        </el-form-item>
        <el-form-item label="采购 SKU">
          <el-select v-model="poForm.skuCode" style="width: 100%">
            <el-option value="SKU-A01" label="SKU-A01 无线充(黑)" />
            <el-option value="SKU-A02" label="SKU-A02 无线充(白)" />
            <el-option value="SKU-B01" label="SKU-B01 瑜伽垫" />
            <el-option value="SKU-C01" label="SKU-C01 宠物饮水机" />
          </el-select>
        </el-form-item>
        <el-form-item label="采购数量">
          <el-input-number v-model="poForm.qty" :min="10" :step="10" />
        </el-form-item>
        <el-form-item label="采购单价 (¥)">
          <el-input-number v-model="poForm.unitCostCny" :min="1" :precision="2" />
        </el-form-item>
        <el-form-item label="目标海外仓">
          <el-select v-model="poForm.targetWarehouseCode" style="width: 100%">
            <el-option value="US_WEST" label="US_WEST (美西洛杉矶仓)" />
            <el-option value="SEA_SG" label="SEA_SG (新加坡樟宜仓)" />
          </el-select>
        </el-form-item>
        <el-form-item label="备注">
          <el-input v-model="poForm.remark" placeholder="如：旺季备货批次" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="poDialog = false">取消</el-button>
        <el-button type="primary" @click="submitPo">保存采购单草稿</el-button>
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
const canManage = computed(() => userStore.hasPermission('scm:manage'))

const tab = ref('head')
const suppliers = ref<any[]>([])
const pos = ref<any[]>([])
const shipments = ref<any[]>([])

const shipDialog = ref(false)
const poDialog = ref(false)

const shipForm = reactive({
  warehouseId: 301,
  transportMode: 'AIR',
  skuCode: 'SKU-A02',
  qty: 120,
  boxCount: 4,
  hsCode: '8504.40.99',
  boxLengthCm: 52,
  boxWidthCm: 42,
  boxHeightCm: 36,
  actualWeightKg: 46
})

const poForm = reactive({
  supplierId: 1,
  skuCode: 'SKU-A02',
  qty: 200,
  unitCostCny: 65.0,
  targetWarehouseCode: 'US_WEST',
  remark: '紧急补货采购'
})

const previewVolWeight = computed(() => {
  return Number((((shipForm.boxLengthCm * shipForm.boxWidthCm * shipForm.boxHeightCm) / 6000) * shipForm.boxCount).toFixed(2))
})

function shipStatusTag(st: string) {
  if (st === 'RECEIVED') return 'success'
  if (st === 'IN_TRANSIT') return 'primary'
  if (st === 'CUSTOMS_CLEARANCE') return 'warning'
  return 'info'
}

async function loadAll() {
  const [sup, poList, shList] = await Promise.all([
    http.get('/scm/suppliers'),
    http.get('/scm/pos'),
    http.get('/scm/shipments')
  ])
  suppliers.value = sup
  pos.value = poList
  shipments.value = shList
}

async function submitPo() {
  await http.post('/scm/pos', poForm)
  ElMessage.success('国内采购单草稿已创建')
  poDialog.value = false
  tab.value = 'po'
  await loadAll()
}

async function approvePo(id: number) {
  await http.post(`/scm/pos/${id}/approve`)
  ElMessage.success('采购单已审批下单')
  await loadAll()
}

async function receivePo(id: number) {
  const res = await http.post(`/scm/pos/${id}/receive`)
  ElMessage.success(
    `收货成功！SKU ${res.skuCode} 移动加权采购成本已从 ¥${res.oldUnitCostCny} 更新为 ¥${res.newWeightedCostCny}，Redis 缓存已同步失效`
  )
  await loadAll()
}

async function submitHeadShipment() {
  await http.post('/scm/shipments', shipForm)
  ElMessage.success('头程发货单已生成，目标海外仓在途库存已同步增加')
  shipDialog.value = false
  await loadAll()
}

async function advanceShipment(id: number) {
  const res = await http.post(`/scm/shipments/${id}/advance`)
  ElMessage.success(`头程单 ${res.shipmentNo} 已推进至：${res.shipmentStatus}（清关：${res.customsStatus}）`)
  await loadAll()
}

async function receiveShipment(id: number) {
  const res = await http.post(`/scm/shipments/${id}/receive`)
  ElMessage.success(`头程单 ${res.shipmentNo} 已在 ${res.warehouseCode} 签收入库，在途核销并原子刷新 Redis 可用库存池！`)
  await loadAll()
}

onMounted(loadAll)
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
.sup-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(260px, 1fr));
  gap: 14px;
}
.sup-card {
  background: #f8fafc;
  border: 1px solid rgba(15, 23, 42, 0.08);
  border-radius: 12px;
  padding: 15px 16px;
}
.sup-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 8px;
}
.sup-rate {
  color: #f59e0b;
  font-weight: 700;
  font-size: 13px;
}
.sup-name {
  font-size: 15px;
  font-weight: 700;
  color: #0f172a;
  margin-bottom: 8px;
}
.sup-meta {
  font-size: 12px;
  color: #475569;
  margin-top: 4px;
}
</style>
