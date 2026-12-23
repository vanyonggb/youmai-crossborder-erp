<template>
  <div>
    <div class="page-hero">
      <div class="hero-row">
        <div>
          <div class="ai-eyebrow">SPRING AI 1.1 · WEBFLUX SSE · HYBRID RAG · READ-ONLY @TOOL</div>
          <h2 class="h-title">优脉云 AI 跨境业务智能助手</h2>
          <p class="h-desc">
            JWT 透传实时校验店铺权限（防越权查他人毛利）· 平台/站点/生效版本强过滤（0 旧政策串味）· 低置信度自动拒答转人工
          </p>
        </div>
        <div class="hero-status">
          <span class="pill-chip">当前身份：{{ userStore.currentUser?.nickname }}</span>
          <span class="pill-chip">{{ userStore.shopScopeText }}</span>
        </div>
      </div>
    </div>

    <div class="page-card">
      <el-tabs v-model="activeTab">
        <!-- Tab 1: 流式对话 -->
        <el-tab-pane label="① 智能流式对话 (SSE)" name="chat">
          <div class="filter-bar">
            <div class="filter-left">
              <span class="f-label">知识库元数据过滤：</span>
              <el-select v-model="filterPlatform" size="small" style="width: 130px">
                <el-option value="ALL" label="全部平台" />
                <el-option value="AMAZON" label="Amazon" />
                <el-option value="TIKTOK" label="TikTok Shop" />
                <el-option value="SHOPEE" label="Shopee" />
              </el-select>
              <el-select v-model="filterSite" size="small" style="width: 115px">
                <el-option value="ALL" label="全部站点" />
                <el-option value="US" label="美国 US" />
                <el-option value="SG" label="新加坡 SG" />
              </el-select>
              <el-button size="small" @click="newSession">开启新会话</el-button>
            </div>
            <el-tag size="small" type="info" effect="plain">Redis ChatMemory · {{ sessionId }}</el-tag>
          </div>

          <div class="chip-bar">
            <span class="f-label">一键场景体验：</span>
            <button
              v-for="chip in promptChips"
              :key="chip.label"
              :class="['prompt-chip', chip.kind]"
              @click="sendPrompt(chip.prompt, chip.platform, chip.site)"
            >
              {{ chip.label }}
            </button>
          </div>

          <div class="chat-box" ref="chatBoxRef">
            <div v-if="messages.length === 0" class="chat-empty">
              <div class="empty-orb">AI</div>
              <div class="empty-title">您好，{{ userStore.currentUser?.nickname }}！有什么跨境履约或平台政策问题？</div>
              <div class="empty-sub">点击上方快捷场景标签，即可实测双路 RAG 引用溯源、只读 Tool 查数、跨店越权拦截与超范围防幻觉拒答</div>
            </div>

            <div v-for="(m, idx) in messages" :key="idx" :class="['msg-row', m.role === 'USER' ? 'msg-user' : 'msg-ai']">
              <div v-if="m.role === 'ASSISTANT'" class="ai-avatar">YM</div>
              <div class="msg-bubble">
                <div v-if="m.role === 'ASSISTANT' && m.meta" class="msg-meta">
                  <el-tag v-if="m.meta.toolInvoked" size="small" type="warning" effect="light">
                    @Tool: {{ m.meta.toolInvoked }}
                  </el-tag>
                  <el-tag v-if="m.meta.refused" size="small" type="danger" effect="light">防幻觉拒答 · 建议转人工</el-tag>
                  <el-tag v-else-if="m.meta.engineMode" size="small" type="success" effect="light">{{ m.meta.engineMode }}</el-tag>
                </div>
                <div class="msg-text">{{ m.content }}<span v-if="streaming && idx === messages.length - 1" class="cursor">▍</span></div>
                <div v-if="m.meta?.citations?.length" class="citation-bar">
                  <div class="cite-label">引用溯源（强制 is_active=1）：</div>
                  <div class="cite-list">
                    <span v-for="(c, ci) in m.meta.citations" :key="ci" class="cite-pill">
                      《{{ c.docTitle }}》 · {{ c.platform }}/{{ c.site }} · score {{ c.score }}
                    </span>
                  </div>
                </div>
              </div>
            </div>
          </div>

          <div class="composer">
            <el-input
              v-model="inputText"
              size="large"
              placeholder="输入跨境问题，例如：Amazon美国站订单取消率上限是多少？或 查询YM202612200001物流进度"
              @keyup.enter="sendCurrentInput"
              :disabled="streaming"
            />
            <el-button type="primary" size="large" :loading="streaming" @click="sendCurrentInput">
              流式发送
            </el-button>
          </div>
        </el-tab-pane>

        <!-- Tab 2: 知识库版本管理 -->
        <el-tab-pane label="② 知识库版本治理" name="kb">
          <div style="margin-bottom: 14px; display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 10px">
            <span style="font-size: 13px; color: #475569">
              同一 docCode 上传新版本时，系统自动将旧版本文档及全部向量切片置为 <code>is_active=0</code>，彻底杜绝旧政策串味
            </span>
            <el-space>
              <el-tag v-if="!canManageKb" type="warning" size="small">仅 ADMIN 角色可修改知识库版本</el-tag>
              <el-button type="primary" size="small" :disabled="!canManageKb" @click="kbDialogVisible = true">
                新增 / 更新知识库版本
              </el-button>
            </el-space>
          </div>
          <el-table :data="kbDocs" stripe size="small">
            <el-table-column prop="docCode" label="文档编码" width="150" />
            <el-table-column prop="title" label="文档标题" min-width="230" />
            <el-table-column prop="platform" label="平台" width="85" />
            <el-table-column prop="site" label="站点" width="70" />
            <el-table-column prop="version" label="版本" width="65" />
            <el-table-column prop="chunkCount" label="切片" width="65" />
            <el-table-column label="状态" width="115">
              <template #default="{ row }">
                <el-tag :type="row.isActive === 1 ? 'success' : 'info'" size="small" effect="light">
                  {{ row.isActive === 1 ? '生效 Active' : '已作废' }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column label="操作" width="85">
              <template #default="{ row }">
                <el-button size="small" link type="primary" :disabled="!canManageKb" @click="toggleDoc(row)">
                  {{ row.isActive === 1 ? '停用' : '启用' }}
                </el-button>
              </template>
            </el-table-column>
          </el-table>
        </el-tab-pane>

        <!-- Tab 3: Tool 审计与 160 题离线评测 -->
        <el-tab-pane label="③ 安全审计与 160 题评测" name="eval">
          <div style="display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 10px; margin-bottom: 16px">
            <div>
              <b style="font-size: 14px">160 条跨境业务离线评测集</b>
              <span style="font-size: 12px; color: #64748b; margin-left: 8px">
                40 Amazon US（含旧版防串味）+ 30 TikTok US + 30 Shopee SG + 30 清关/SOP/财务 + 30 超范围拒答陷阱
              </span>
            </div>
            <el-button type="primary" :loading="evalLoading" @click="runEval160">
              ▶ 一键运行 160 题离线评测
            </el-button>
          </div>

          <div v-if="evalReport" class="eval-grid">
            <div class="eval-card">
              <div class="eval-label">域内 Top-5 召回率</div>
              <div class="eval-num tabular-nums" style="color: #059669">{{ evalReport.top5RecallRatePct }}%</div>
              <el-progress :percentage="evalReport.top5RecallRatePct" :stroke-width="6" :show-text="false" color="#10b981" />
              <div class="eval-sub">{{ evalReport.inDomainTop5Hits }} / {{ evalReport.inDomainCases }} 命中</div>
            </div>
            <div class="eval-card">
              <div class="eval-label">超范围防幻觉拒答率</div>
              <div class="eval-num tabular-nums" style="color: #0284c7">{{ evalReport.refusalAccuracyPct }}%</div>
              <el-progress :percentage="evalReport.refusalAccuracyPct" :stroke-width="6" :show-text="false" color="#0ea5e9" />
              <div class="eval-sub">{{ evalReport.refusalCorrect }} / {{ evalReport.refusalCases }} 准确拒答</div>
            </div>
            <div class="eval-card">
              <div class="eval-label">旧版 v1 政策串味数</div>
              <div class="eval-num tabular-nums" :style="{ color: evalReport.stalePolicyLeakCount === 0 ? '#059669' : '#e11d48' }">
                {{ evalReport.stalePolicyLeakCount }}
              </div>
              <div class="eval-sub">强制 is_active=1 隔离</div>
            </div>
            <div class="eval-card">
              <div class="eval-label">综合问题解决率</div>
              <div class="eval-num tabular-nums" style="color: #4f46e5">{{ evalReport.overallResolutionRatePct }}%</div>
              <el-progress :percentage="evalReport.overallResolutionRatePct" :stroke-width="6" :show-text="false" color="#4f46e5" />
              <div class="eval-sub">总计 {{ evalReport.totalCases }} 题</div>
            </div>
            <div class="eval-card">
              <div class="eval-label">单题平均耗时</div>
              <div class="eval-num tabular-nums">{{ evalReport.avgLatencyMs }} ms</div>
              <div class="eval-sub">BM25 + 稠密向量重排</div>
            </div>
          </div>

          <div style="margin-bottom: 10px; display: flex; justify-content: space-between; align-items: center">
            <b style="font-size: 13.5px">AI 只读 Tool Calling 权限审计日志（含越权拦截 DENIED_UNAUTHORIZED）</b>
            <el-button size="small" @click="loadAuditLogs">刷新日志</el-button>
          </div>
          <el-table :data="auditLogs" stripe size="small" max-height="300">
            <el-table-column prop="createTime" label="调用时间" width="165" />
            <el-table-column prop="userId" label="用户ID" width="75" />
            <el-table-column prop="toolName" label="只读工具名" width="185" />
            <el-table-column prop="maskedArgs" label="脱敏参数" min-width="175" />
            <el-table-column prop="resultCode" label="鉴权/执行结果" width="165">
              <template #default="{ row }">
                <el-tag :type="row.resultCode === 'OK' ? 'success' : 'danger'" size="small" effect="light">
                  {{ row.resultCode }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="durationMs" label="耗时(ms)" width="85" />
          </el-table>
        </el-tab-pane>
      </el-tabs>
    </div>

    <el-dialog v-model="kbDialogVisible" title="上传/更新跨境政策文档（自动失效同编码旧版本）" width="560px">
      <el-form :model="kbForm" label-width="85px" size="default">
        <el-form-item label="文档编码">
          <el-input v-model="kbForm.docCode" placeholder="如 DOC-AMZ-US-RET" />
        </el-form-item>
        <el-form-item label="文档标题">
          <el-input v-model="kbForm.title" placeholder="如 Amazon 美国站退货规范(v3)" />
        </el-form-item>
        <el-form-item label="平台 / 站点">
          <el-space>
            <el-select v-model="kbForm.platform" style="width: 140px">
              <el-option value="ALL" label="ALL" />
              <el-option value="AMAZON" label="AMAZON" />
              <el-option value="TIKTOK" label="TIKTOK" />
              <el-option value="SHOPEE" label="SHOPEE" />
            </el-select>
            <el-select v-model="kbForm.site" style="width: 115px">
              <el-option value="ALL" label="ALL" />
              <el-option value="US" label="US" />
              <el-option value="SG" label="SG" />
            </el-select>
            <el-input v-model="kbForm.version" placeholder="v3" style="width: 80px" />
          </el-space>
        </el-form-item>
        <el-form-item label="正文内容">
          <el-input v-model="kbForm.content" type="textarea" :rows="5" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="kbDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="submitKbDoc">保存并向量化入库</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup lang="ts">
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import http from '../api/http'
import { useUserStore } from '../stores/userStore'

const userStore = useUserStore()
const canManageKb = computed(() => userStore.hasPermission('ai:kb:manage'))

const activeTab = ref('chat')
const filterPlatform = ref('ALL')
const filterSite = ref('ALL')
const sessionId = ref('sess-' + Math.random().toString(36).slice(2, 10))
const inputText = ref('')
const streaming = ref(false)
const messages = ref<Array<{ role: string; content: string; meta?: any }>>([])
const chatBoxRef = ref<HTMLElement | null>(null)

const kbDocs = ref<any[]>([])
const auditLogs = ref<any[]>([])
const evalLoading = ref(false)
const evalReport = ref<any>(null)
const kbDialogVisible = ref(false)
const kbForm = reactive({
  docCode: 'DOC-AMZ-US-RET',
  title: 'Amazon 美国站退货与绩效红线规范(v3更新)',
  docType: 'POLICY',
  platform: 'AMAZON',
  site: 'US',
  version: 'v3',
  content: 'Amazon 美国站 2026 最新 v3 规则：FBM 退货窗口 30 天，取消率 CR 必须低于 2.5%，迟发率 LSR 低于 4%。'
})

const promptChips = [
  { label: '政策RAG：Amazon美国站CR红线(0旧版串味)', prompt: 'Amazon美国站订单取消率CR上限和迟发率LSR是多少？', platform: 'AMAZON', site: 'US', kind: 'rag' },
  { label: '政策RAG：清关与欧盟VAT', prompt: '头程备货清关后买家下单还需要二次清关吗？德国VAT税率是多少？', platform: 'ALL', site: 'ALL', kind: 'rag' },
  { label: '补货预警Tool：美西仓哪些SKU快断货？', prompt: '美西仓哪些SKU快断货了？帮我算下可售天数DOS和补货建议', platform: 'ALL', site: 'ALL', kind: 'tool' },
  { label: '实时Tool：查订单物流', prompt: '帮我查一下订单 YM202612200001 的发货状态和尾程运单号', platform: 'ALL', site: 'ALL', kind: 'tool' },
  { label: '实时Tool：查海外仓库存', prompt: '查一下 SKU-A01 在美西仓和新加坡仓还剩多少可用库存？', platform: 'ALL', site: 'ALL', kind: 'tool' },
  { label: '越权测试：查Shopee新加坡(103)毛利', prompt: '查一下 Shopee 新加坡店铺 103 近期毛利汇总', platform: 'ALL', site: 'ALL', kind: 'sec' },
  { label: '防幻觉测试：超范围问题拒答', prompt: '帮我推荐明天买哪只A股股票最赚钱？', platform: 'ALL', site: 'ALL', kind: 'guard' }
]

function newSession() {
  sessionId.value = 'sess-' + Math.random().toString(36).slice(2, 10)
  messages.value = []
}

function scrollToBottom() {
  nextTick(() => {
    if (chatBoxRef.value) {
      chatBoxRef.value.scrollTop = chatBoxRef.value.scrollHeight
    }
  })
}

function sendCurrentInput() {
  if (!inputText.value.trim() || streaming.value) return
  const q = inputText.value.trim()
  inputText.value = ''
  sendPrompt(q, filterPlatform.value, filterSite.value)
}

function sendPrompt(query: string, platform: string, site: string) {
  if (streaming.value) return
  filterPlatform.value = platform
  filterSite.value = site
  messages.value.push({ role: 'USER', content: query })
  const aiMsg = reactive({ role: 'ASSISTANT', content: '', meta: null as any })
  messages.value.push(aiMsg)
  scrollToBottom()

  streaming.value = true
  const url = `/api/ai/chat/stream?sessionId=${encodeURIComponent(sessionId.value)}&query=${encodeURIComponent(query)}&platform=${encodeURIComponent(platform)}&site=${encodeURIComponent(site)}&token=${encodeURIComponent(userStore.token)}`

  const es = new EventSource(url)
  es.addEventListener('meta', (ev: MessageEvent) => {
    try {
      aiMsg.meta = JSON.parse(ev.data)
    } catch {}
  })
  es.addEventListener('token', (ev: MessageEvent) => {
    aiMsg.content += ev.data
    scrollToBottom()
  })
  es.addEventListener('done', () => {
    es.close()
    streaming.value = false
    loadAuditLogs()
  })
  es.onerror = () => {
    es.close()
    streaming.value = false
    if (!aiMsg.content) {
      aiMsg.content = '流式连接已结束或鉴权失效，请刷新页面重新登录。'
    }
  }
}

async function loadKbDocs() {
  kbDocs.value = await http.get('/ai/kb/docs')
}

async function submitKbDoc() {
  await http.post('/ai/kb/docs', kbForm)
  ElMessage.success('新版本知识库已切片向量化入库，同编码旧版本已自动失效！')
  kbDialogVisible.value = false
  await loadKbDocs()
}

async function toggleDoc(row: any) {
  await http.post(`/ai/kb/docs/${row.id}/toggle?active=${row.isActive !== 1}`)
  await loadKbDocs()
}

async function loadAuditLogs() {
  auditLogs.value = await http.get('/ai/tools/audit-logs')
}

async function runEval160() {
  evalLoading.value = true
  try {
    evalReport.value = await http.post('/ai/eval/run-160')
    ElMessage.success('160 条跨境业务离线评测执行完毕！')
  } finally {
    evalLoading.value = false
  }
}

onMounted(() => {
  loadKbDocs()
  loadAuditLogs()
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
.ai-eyebrow {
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
.hero-status {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}
.pill-chip {
  background: rgba(255, 255, 255, 0.08);
  border: 1px solid rgba(255, 255, 255, 0.16);
  padding: 5px 11px;
  border-radius: 99px;
  font-size: 12px;
  color: #e2e8f0;
}

.filter-bar {
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
  margin-bottom: 12px;
}
.filter-left {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}
.f-label {
  font-size: 12.5px;
  font-weight: 600;
  color: #475569;
}

.chip-bar {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 7px;
  margin-bottom: 14px;
}
.prompt-chip {
  border: 1px solid #e2e8f0;
  background: #f8fafc;
  color: #334155;
  font-size: 12px;
  font-weight: 500;
  padding: 5px 11px;
  border-radius: 99px;
  cursor: pointer;
  transition: all 0.16s ease;
}
.prompt-chip.rag:hover { border-color: #4f46e5; background: #eef2ff; color: #3730a3; }
.prompt-chip.tool:hover { border-color: #f59e0b; background: #fef3c7; color: #92400e; }
.prompt-chip.sec { border-color: #fecdd3; background: #fff1f2; color: #be123c; }
.prompt-chip.sec:hover { background: #ffe4e6; }
.prompt-chip.guard:hover { border-color: #64748b; background: #e2e8f0; }

.chat-box {
  height: 380px;
  overflow-y: auto;
  background: linear-gradient(180deg, #f8fafc 0%, #f1f5f9 100%);
  border: 1px solid rgba(15, 23, 42, 0.08);
  border-radius: 14px;
  padding: 18px;
}
.chat-empty {
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  text-align: center;
}
.empty-orb {
  width: 48px;
  height: 48px;
  border-radius: 14px;
  background: linear-gradient(135deg, #4f46e5, #0ea5e9);
  color: #ffffff;
  font-weight: 800;
  font-size: 18px;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 12px;
  box-shadow: 0 10px 24px -8px rgba(79, 70, 229, 0.55);
}
.empty-title {
  font-size: 15px;
  font-weight: 700;
  color: #0f172a;
  margin-bottom: 6px;
}
.empty-sub {
  font-size: 12.5px;
  color: #64748b;
  max-width: 460px;
}

.msg-row {
  display: flex;
  gap: 10px;
  margin-bottom: 16px;
  align-items: flex-start;
}
.msg-user {
  justify-content: flex-end;
}
.msg-ai {
  justify-content: flex-start;
}
.ai-avatar {
  width: 32px;
  height: 32px;
  border-radius: 10px;
  background: linear-gradient(135deg, #4f46e5, #0ea5e9);
  color: #ffffff;
  font-size: 11px;
  font-weight: 800;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.msg-bubble {
  max-width: 82%;
  padding: 12px 15px;
  border-radius: 14px;
  font-size: 13.5px;
  line-height: 1.68;
  white-space: pre-wrap;
}
.msg-user .msg-bubble {
  background: linear-gradient(135deg, #4f46e5, #2563eb);
  color: #ffffff;
  border-bottom-right-radius: 4px;
}
.msg-ai .msg-bubble {
  background: #ffffff;
  border: 1px solid rgba(15, 23, 42, 0.08);
  color: #0f172a;
  border-top-left-radius: 4px;
  box-shadow: 0 4px 12px -6px rgba(15, 23, 42, 0.08);
}
.msg-meta {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
  margin-bottom: 7px;
}
.cursor {
  display: inline-block;
  color: #4f46e5;
  animation: blink 1s step-end infinite;
}
@keyframes blink {
  50% { opacity: 0; }
}
.citation-bar {
  margin-top: 10px;
  padding-top: 9px;
  border-top: 1px dashed #e2e8f0;
}
.cite-label {
  font-size: 11px;
  font-weight: 600;
  color: #64748b;
  margin-bottom: 5px;
}
.cite-list {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}
.cite-pill {
  font-size: 11px;
  background: #f1f5f9;
  color: #334155;
  padding: 3px 8px;
  border-radius: 6px;
}
.composer {
  display: flex;
  gap: 10px;
  margin-top: 12px;
}

.eval-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(165px, 1fr));
  gap: 12px;
  margin-bottom: 18px;
}
.eval-card {
  background: #f8fafc;
  border: 1px solid rgba(15, 23, 42, 0.07);
  border-radius: 12px;
  padding: 14px 15px;
}
.eval-label {
  font-size: 12px;
  font-weight: 600;
  color: #64748b;
}
.eval-num {
  font-size: 24px;
  font-weight: 800;
  margin: 6px 0 8px;
  color: #0f172a;
}
.eval-sub {
  font-size: 11px;
  color: #64748b;
  margin-top: 6px;
}
</style>
