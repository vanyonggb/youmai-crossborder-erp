<template>
  <div>
    <div class="page-hero">
      <div class="hero-row">
        <div>
          <div class="eyebrow">ENTERPRISE SPRING AOP OPERATION AUDIT TRAIL</div>
          <h2 class="h-title">全局敏感操作审计中心</h2>
          <p class="h-desc">
            基于 Spring AOP <code>@AuditAction</code> 切面无侵入记录采购、头程签收、海外仓推单、动态分仓配置、售后质检红冲与财务对账全链路操作
          </p>
        </div>
        <el-space>
          <el-select v-model="modFilter" size="default" style="width: 135px" @change="load">
            <el-option value="ALL" label="全部模块" />
            <el-option value="SCM" label="供应链 SCM" />
            <el-option value="OMS" label="履约 OMS" />
            <el-option value="RMA" label="售后 RMA" />
            <el-option value="FMS" label="财务 FMS" />
            <el-option value="AI" label="智能体 AI" />
          </el-select>
          <el-select v-model="statusFilter" size="default" style="width: 125px" @change="load">
            <el-option value="ALL" label="全部结果" />
            <el-option value="SUCCESS" label="SUCCESS" />
            <el-option value="DENIED" label="DENIED" />
            <el-option value="FAILED" label="FAILED" />
          </el-select>
          <el-button type="primary" @click="load">刷新审计</el-button>
        </el-space>
      </div>
    </div>

    <div class="page-card">
      <el-table :data="logs" stripe size="small">
        <el-table-column prop="createTime" label="发生时间" width="165" />
        <el-table-column label="操作人 / 角色" width="150">
          <template #default="{ row }">
            <b>{{ row.username }}</b>
            <el-tag size="small" effect="plain" style="margin-left: 6px">{{ row.roleCode }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="module" label="模块" width="85">
          <template #default="{ row }">
            <el-tag size="small" effect="light">{{ row.module }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="action" label="动作编码" width="195" />
        <el-table-column prop="targetRef" label="目标对象" min-width="145" />
        <el-table-column prop="detail" label="审计详情" min-width="220" show-overflow-tooltip />
        <el-table-column label="状态" width="95">
          <template #default="{ row }">
            <el-tag :type="row.status === 'SUCCESS' ? 'success' : 'danger'" size="small" effect="light">
              {{ row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="durationMs" label="耗时(ms)" width="85" align="right" />
      </el-table>
    </div>
  </div>
</template>

<script setup lang="ts">
import { onMounted, ref } from 'vue'
import http from '../api/http'

const modFilter = ref('ALL')
const statusFilter = ref('ALL')
const logs = ref<any[]>([])

async function load() {
  logs.value = await http.get('/audit/logs', {
    params: { module: modFilter.value, status: statusFilter.value }
  })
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
</style>
