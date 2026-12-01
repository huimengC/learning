<template>
  <div class="agent-workbench">
    <header class="workbench-header">
      <h2><el-icon><Cpu /></el-icon> DocAI Agent Workbench</h2>
      <p>统一查看工具能力、Agent 计划执行、审批闭环、任务历史进度。</p>
      <router-link to="/interview">基于简历的模拟面试</router-link>
    </header>

    <!-- 整个页面用 el-scrollbar 包裹 -->
    <el-scrollbar class="workbench-scrollbar">
      <div class="workbench-content">
        <el-card class="overview-card" shadow="hover">
          <div class="overview-header">
            <span>工作台总览</span>
            <div class="actions">
              <el-button type="primary" size="small" @click="fetchOverview" :loading="loading">刷新总览</el-button>
            </div>
          </div>
          <el-row :gutter="20" class="stat-row" v-if="overviewData">
            <el-col :span="4"><div class="stat-box"><div class="num">{{ overviewData.tools?.length || 0 }}</div><div class="label">可用工具</div></div></el-col>
            <el-col :span="4"><div class="stat-box"><div class="num">{{ overviewData.tasks?.length || 0 }}</div><div class="label">Agent 任务</div></div></el-col>
            <el-col :span="4"><div class="stat-box"><div class="num">{{ overviewData.knowledgeJobs?.length || 0 }}</div><div class="label">知识索引任务</div></div></el-col>
          </el-row>
        </el-card>

        <el-row :gutter="20" class="main-layout">
          <el-col :span="8">
            <el-card class="box-card" shadow="hover">
              <template #header>
                <div class="card-title">1. 工具能力 Schema ({{ toolsList.length }}个)</div>
              </template>
              <!-- 工具列表用 el-scrollbar -->
              <el-scrollbar max-height="400px" v-loading="loading">
                <div class="tools-list">
                  <div v-for="tool in toolsList" :key="tool.name" class="tool-item">
                    <div class="tool-head">
                      <span class="tool-name">{{ tool.name }}</span>
                      <el-tag size="small" :type="tool.risk_level === 'DESTRUCTIVE' ? 'danger' : (tool.risk_level === 'WRITE' ? 'warning' : 'success')">
                        {{ tool.risk_level || 'READ' }}
                      </el-tag>
                    </div>
                    <div class="tool-desc">{{ tool.description }}</div>
                  </div>
                </div>
              </el-scrollbar>
            </el-card>

            <el-card class="box-card mt-20" shadow="hover">
              <template #header>
                <div class="card-title">2. 危险操作审批 (Action Required)</div>
              </template>
              <div v-if="executionResult?.approval" class="mb-15">
                <p>待确认操作：{{ executionResult.approval.tool }}</p>
                <pre>{{ JSON.stringify(executionResult.approval.arguments, null, 2) }}</pre>
              </div>
              <div class="approval-actions">
                <el-button type="primary" @click="handleConfirmApproval" :loading="executing">确认继续</el-button>
                <el-button type="danger" plain @click="handleCancelApproval">取消拒绝</el-button>
              </div>
            </el-card>
          </el-col>

          <el-col :span="16">
            <el-card class="box-card" shadow="hover">
              <template #header>
                <div class="card-title">3. 执行 Agent 任务</div>
              </template>
              <el-input
                  v-model="agentPrompt"
                  type="textarea"
                  :rows="4"
                  placeholder="例如：帮我把刚才的会议纪要总结一下，然后生成一份PPT存到本地..."
                  style="margin-bottom: 15px;"
              />
              <div class="execute-actions">
                <el-button type="primary" size="large" @click="executeAgent" :loading="executing">
                  <el-icon><VideoPlay /></el-icon> 立即执行
                </el-button>
                <el-button v-if="executing && activeRunId" @click="cancelCurrentRun" type="danger" plain>取消任务</el-button>
              </div>
              <el-alert v-if="progressEvents.length" :title="`执行进度：${progressEvents.at(-1).event}`" type="info" :closable="false" />
              <div v-if="executionResult?.status === 'input_required'" class="mt-20">
                <el-alert :title="executionResult.inputRequest.question" type="warning" :closable="false" />
                <el-input v-model="humanInput" type="textarea" :rows="3" placeholder='补充请求的信息；参数请填写 JSON，例如 {"id": 1}' />
                <el-button @click="submitHumanInput" type="primary" :loading="executing">补充信息并继续</el-button>
              </div>

              <!-- 执行结果用 el-scrollbar -->
              <div class="result-viewer" v-if="executionResult">
                <h4>执行结果 / Timeline</h4>
                <section v-for="item in knowledgeResults" :key="item.stepId" role="region" aria-label="知识库回答与来源" class="knowledge-evidence">
                  <p v-if="item.data.answer">{{ item.data.answer }}</p>
                  <p v-if="!(item.data.sources || item.data.matches)?.length">未检索到可引用的内容。</p>
                  <ol>
                    <li v-for="(source, index) in (item.data.sources || item.data.matches)" :key="`${source.documentId}:${source.version}:${source.chunk}`">
                      <strong>来源 [{{ source.position || index + 1 }}] · 文档 {{ source.documentId }} · 检索版本 {{ source.version }} · 片段 {{ source.chunk }}</strong>
                      <p>{{ source.content }}</p>
                      <div>索引内容哈希：<code>{{ source.contentHash }}</code></div>
                      <router-link :to="`/editor/${encodeURIComponent(source.documentId)}`">查看文档（当前版本）</router-link>
                    </li>
                  </ol>
                </section>
                <el-scrollbar max-height="300px">
                  <pre class="json-code">{{ JSON.stringify(executionResult, null, 2) }}</pre>
                </el-scrollbar>
              </div>
            </el-card>

            <el-card class="box-card mt-20" shadow="hover">
              <template #header>
                <div class="card-title">4. 任务历史记录</div>
              </template>
              <!-- 任务历史表格用 el-scrollbar -->
              <el-scrollbar max-height="400px">
                <el-table :data="tasksHistory" stripe style="width: 100%" size="small">
                  <el-table-column prop="traceId" label="Trace ID" width="220" show-overflow-tooltip />
                  <el-table-column prop="task" label="任务内容" show-overflow-tooltip />
                  <el-table-column prop="status" label="状态" width="100">
                    <template #default="{ row }">
                      <el-tag :type="row.status === 'success' ? 'success' : (row.status === 'action_required' ? 'warning' : 'info')">
                        {{ row.status }}
                      </el-tag>
                    </template>
                  </el-table-column>
                  <el-table-column label="操作" width="100">
                    <template #default="{ row }">
                      <el-button type="primary" link @click="viewTaskDetail(row.traceId)">查看详情</el-button>
                    </template>
                  </el-table-column>
                </el-table>
              </el-scrollbar>
            </el-card>
          </el-col>
        </el-row>
      </div>
    </el-scrollbar>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { agentApi } from '../../api/agent'
import { ElMessage } from 'element-plus'

// 数据状态
const loading = ref(false)
const executing = ref(false)
const overviewData = ref(null)
const toolsList = ref([])
const tasksHistory = ref([])

// 表单输入
const agentPrompt = ref('')
const approvalToken = ref('')
const executionResult = ref(null)
const knowledgeResults = computed(() => (executionResult.value?.toolResults || []).filter(item => ['knowledge.query', 'knowledge.search'].includes(item.toolName)))
const activeRunId = ref('')
const progressEvents = ref([])
const humanInput = ref('')
const recordProgress = event => {
  if (event.data.runId) activeRunId.value = event.data.runId
  progressEvents.value.push(event)
}
const submitHumanInput = async () => {
  executing.value = true
  try {
    const value = humanInput.value.trim()
    const input = value.startsWith('{') ? JSON.parse(value) : value
    if (!value) throw new Error('请先补充请求的信息')
    const response = await agentApi.resumeWithInput(executionResult.value.runId, input, recordProgress)
    executionResult.value = response.data
    approvalToken.value = response.data.approvalToken || ''
    humanInput.value = ''
    await fetchOverview()
  } catch (error) {
    ElMessage.error(error.message || '补充信息失败')
  } finally {
    executing.value = false
  }
}
const cancelCurrentRun = async () => {
  await agentApi.cancelTask(activeRunId.value)
  ElMessage.info('任务已取消')
}

// 1. 获取全局大盘数据
const fetchOverview = async () => {
  loading.value = true
  try {
    const res = await agentApi.getOverview()
    overviewData.value = res.data
    toolsList.value = res.data.tools || []
    tasksHistory.value = res.data.tasks || []
  } catch (e) {
    ElMessage.error('获取工作台数据失败')
  } finally {
    loading.value = false
  }
}

// 2. 发起 Agent 任务
const executeAgent = async () => {
  if (!agentPrompt.value.trim()) return ElMessage.warning('请输入指令')

  executing.value = true
  executionResult.value = null
  activeRunId.value = ''
  progressEvents.value = []
  try {
    const res = await agentApi.executeTask({
      task: agentPrompt.value,
      context: {}
    }, recordProgress)
    executionResult.value = res.data

    // 如果需要审批
    if (res.data.status === 'action_required') {
      ElMessage.warning('触发高危操作，请在左侧面板进行审批！')
      approvalToken.value = res.data.approvalToken
    } else if (res.data.status === 'input_required') {
      ElMessage.info('请补充任务所需的信息后继续')
    } else if (res.data.status === 'success') {
      ElMessage.success('执行完毕')
    } else if (res.data.status === 'authentication_required') {
      ElMessage.warning(res.data.error || '请重新登录并授权此任务')
    } else if (res.data.status === 'cancelled') {
      ElMessage.info('任务已取消')
    } else if (res.data.status === 'failed') {
      ElMessage.error(res.data.error || '任务执行失败')
    }

    fetchOverview() // 刷新列表
  } catch (e) {
    ElMessage.error(e.message || '执行失败')
  } finally {
    executing.value = false
  }
}

// 3. 审批通过
const handleConfirmApproval = async () => {
  if (!approvalToken.value || !executionResult.value?.runId) return ElMessage.warning('请先选择等待审批的任务')
  executing.value = true
  try {
    const res = await agentApi.confirmApproval(executionResult.value.runId, approvalToken.value, recordProgress)
    ElMessage.info(res.data.status === 'success' ? '任务已完成' : '任务已更新，请查看当前状态')
    executionResult.value = res.data
    approvalToken.value = res.data.approvalToken || ''
    fetchOverview()
  } catch (e) {
    ElMessage.error('审批格式错误或执行失败')
  } finally {
    executing.value = false
  }
}

// 4. 审批拒绝
const handleCancelApproval = async () => {
  if (!approvalToken.value) return
  try {
    await agentApi.cancelApproval(approvalToken.value)
    ElMessage.success('已丢弃该审批')
    approvalToken.value = ''
    fetchOverview()
  } catch (e) {
    ElMessage.error('取消失败')
  }
}

// 查看任务详情
const viewTaskDetail = async (traceId) => {
  try {
    const res = await agentApi.getTaskHistory(traceId)
    executionResult.value = res.data // 直接在右侧的 JSON 框里展示快照
    approvalToken.value = res.data.approvalToken || ''
    ElMessage.success('已加载任务快照')
  } catch (e) { ElMessage.error(e.message || '任务快照读取失败') }
}

onMounted(() => {
  fetchOverview()
})
</script>

<style scoped>
.agent-workbench {
  height: 100vh;
  display: flex;
  flex-direction: column;
  background: #f0f2f5;
  overflow: hidden; /* 防止整个页面出现双滚动条 */
}

.workbench-header {
  background: #3370ff;
  color: #fff;
  padding: 20px 30px;
  flex-shrink: 0; /* 固定头部 */
}

.workbench-header h2 {
  margin: 0 0 8px 0;
  display: flex;
  align-items: center;
  gap: 10px;
}

.workbench-header p {
  margin: 0;
  font-size: 14px;
  opacity: 0.9;
}

/* 👇 整个内容区域的滚动容器 */
.workbench-scrollbar {
  flex: 1;
  overflow: hidden;
}

.workbench-content {
  padding: 20px 30px;
}

.mt-20 {
  margin-top: 20px;
}

/* 概览卡片 */
.overview-card {
  margin-bottom: 20px;
  border-radius: 8px;
}

.overview-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 15px;
  font-weight: bold;
}

.stat-box {
  background: #f8f9fa;
  padding: 15px;
  border-radius: 6px;
  text-align: center;
}

.stat-box .num {
  font-size: 24px;
  font-weight: bold;
  color: #3370ff;
}

.stat-box .label {
  font-size: 12px;
  color: #8f959e;
  margin-top: 5px;
}

/* 工具列表 */
.tools-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-right: 10px;
}

.tool-item {
  border: 1px solid #ebeef5;
  padding: 10px 15px;
  border-radius: 6px;
  background: #fff;
  transition: all 0.2s;
}

.tool-item:hover {
  border-color: #3370ff;
  box-shadow: 0 2px 8px rgba(51, 112, 255, 0.1);
}

.tool-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 6px;
}

.tool-name {
  font-weight: bold;
  color: #1f2329;
}

.tool-desc {
  font-size: 12px;
  color: #646a73;
  line-height: 1.5;
}

/* 审批操作 */
.approval-actions {
  display: flex;
  gap: 10px;
}

/* 执行与代码展示区 */
.execute-actions {
  display: flex;
  justify-content: flex-end;
}

.result-viewer {
  margin-top: 20px;
  background: #1e1e1e;
  border-radius: 8px;
  padding: 15px;
}

.result-viewer h4 {
  color: #8f959e;
  margin: 0 0 10px 0;
  font-size: 13px;
}

.json-code {
  margin: 0;
  color: #a9b7c6;
  font-family: 'Consolas', 'Monaco', 'Courier New', monospace;
  white-space: pre-wrap;
  word-break: break-all;
  font-size: 13px;
  line-height: 1.6;
}

/* 卡片样式 */
.box-card {
  border-radius: 8px;
}

.card-title {
  font-weight: bold;
  color: #1f2329;
}
</style>
