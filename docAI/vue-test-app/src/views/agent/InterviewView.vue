<template>
  <main class="interview-page">
    <header>
      <div><h1>简历模拟面试</h1><p>选择或上传简历，按目标岗位逐题练习，结束后查看实际问答的反馈。</p></div>
      <router-link to="/agent-workbench">返回 Agent 工作台</router-link>
    </header>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <div class="interview-layout">
      <aside>
        <el-card>
          <template #header>准备面试</template>
          <label for="resume-upload">上传简历</label>
          <input id="resume-upload" type="file" accept=".pdf,.doc,.docx,.txt" :disabled="busy" @change="uploadResume" />
          <p class="hint">PDF、Word 或 TXT；文件将通过现有文件服务导入为你的简历文档。</p>
          <form @submit.prevent="startInterview">
            <label for="resume-document">简历文档</label>
            <select id="resume-document" v-model="form.resumeDocumentId" required :disabled="busy">
              <option value="" disabled>请选择有权访问的简历文档</option>
              <option v-for="document in documents" :key="document.id" :value="document.id">{{ document.title }}</option>
            </select>
            <label for="target-role">目标岗位</label>
            <input id="target-role" v-model="form.targetRole" required maxlength="120" :disabled="busy" />
            <label for="job-description">岗位描述（可选）</label>
            <textarea id="job-description" v-model="form.jobDescription" rows="3" maxlength="10000" :disabled="busy" />
            <label for="question-count">面试题数</label>
            <input id="question-count" v-model.number="form.maxQuestions" type="number" min="1" max="10" required :disabled="busy" />
            <el-button native-type="submit" type="primary" :loading="busy">开始模拟面试</el-button>
          </form>
        </el-card>
        <el-card class="recent">
          <template #header>最近的面试</template>
          <p v-if="!recent.length" class="hint">尚无面试记录。</p>
          <ul v-else>
            <li v-for="item in recent" :key="item.interviewId">
              <button type="button" :disabled="busy" @click="openInterview(item.interviewId)">{{ item.targetRole }} · {{ item.status === 'completed' ? '已结束' : '进行中' }}</button>
            </li>
          </ul>
        </el-card>
      </aside>
      <section v-if="session" class="dialogue">
        <el-card>
          <template #header>{{ session.targetRole }} · 已回答 {{ session.answered }}/{{ session.maxQuestions }} 题 · 简历版本 {{ session.resumeVersion }}</template>
          <div role="log" aria-label="面试问答记录" aria-live="polite" class="messages">
            <article v-for="(message, index) in session.messages" :key="index" :class="message.role">
              <strong>{{ message.role === 'assistant' ? '面试官' : '你' }}</strong>
              <p>{{ message.content }}</p>
            </article>
          </div>
          <form v-if="session.status === 'in_progress'" @submit.prevent="submitAnswer" class="answer-form">
            <label for="candidate-answer">你的回答</label>
            <textarea id="candidate-answer" v-model="answer" rows="5" maxlength="12000" required :disabled="busy" />
            <div class="actions">
              <el-button type="primary" native-type="submit" :loading="busy">提交回答</el-button>
              <el-button :disabled="busy" @click="finishInterview">结束并生成报告</el-button>
            </div>
          </form>
          <section v-else data-testid="interview-report" aria-label="面试报告" class="report">
            <h2>面试报告</h2><p>{{ session.report }}</p>
          </section>
        </el-card>
      </section>
      <el-card v-else class="empty"><p>准备好简历和目标岗位后开始。进行中的面试可以从左侧记录继续。</p></el-card>
    </div>
  </main>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { interviewApi } from '../../api/interview'
import { fileApi } from '../../api/file'
import { docApi } from '../../api/document'

const documents = ref([])
const recent = ref([])
const session = ref(null)
const answer = ref('')
const busy = ref(false)
const error = ref('')
const form = reactive({ resumeDocumentId: '', targetRole: '', jobDescription: '', maxQuestions: 5 })
const errorMessage = caught => caught.response?.data?.detail || caught.message
const refreshRecent = async () => { recent.value = (await interviewApi.list()).data }
const loadInterview = async id => { session.value = (await interviewApi.get(id)).data }

async function uploadResume(event) {
  const file = event.target.files[0]
  if (!file) return
  busy.value = true; error.value = ''
  try {
    const uploaded = await fileApi.upload(file)
    const created = await docApi.createDoc({ title: file.name, fileId: uploaded.data.fileId, category: '简历', tags: ['简历'] })
    documents.value.unshift(created.data)
    form.resumeDocumentId = created.data.id
  } catch (caught) { error.value = errorMessage(caught) }
  finally { busy.value = false; event.target.value = '' }
}
async function startInterview() {
  busy.value = true; error.value = ''
  try {
    const response = await interviewApi.start({ ...form })
    await loadInterview(response.data.interviewId)
    answer.value = ''
    await refreshRecent()
  } catch (caught) { error.value = errorMessage(caught) }
  finally { busy.value = false }
}
async function openInterview(id) {
  busy.value = true; error.value = ''
  try { await loadInterview(id); answer.value = '' }
  catch (caught) { error.value = errorMessage(caught) }
  finally { busy.value = false }
}
async function submitAnswer() {
  busy.value = true; error.value = ''
  try {
    await interviewApi.answer(session.value.interviewId, { answer: answer.value, questionNumber: session.value.asked })
    await loadInterview(session.value.interviewId)
    answer.value = ''
    await refreshRecent()
  } catch (caught) { error.value = errorMessage(caught) }
  finally { busy.value = false }
}
async function finishInterview() {
  busy.value = true; error.value = ''
  try {
    await interviewApi.report(session.value.interviewId)
    await loadInterview(session.value.interviewId)
    await refreshRecent()
  } catch (caught) { error.value = errorMessage(caught) }
  finally { busy.value = false }
}
onMounted(async () => {
  try {
    const [docs, interviews] = await Promise.all([docApi.searchDocs(''), interviewApi.list()])
    documents.value = docs.data; recent.value = interviews.data
  } catch (caught) { error.value = errorMessage(caught) }
})
</script>

<style scoped>
.interview-page { max-width: 1280px; margin: auto; padding: 28px; color: #243247; }
header { display: flex; justify-content: space-between; align-items: center; gap: 20px; margin-bottom: 24px; }
h1 { margin: 0 0 10px; font-size: 26px; } header p, .hint { color: #65748b; font-size: 14px; line-height: 1.6; }
.interview-layout { display: grid; grid-template-columns: 340px minmax(0, 1fr); gap: 24px; margin-top: 18px; align-items: start; }
form, aside .el-card { display: grid; gap: 12px; } label { display: block; font-weight: 600; margin-top: 10px; }
input:not([type=file]), select, textarea { box-sizing: border-box; width: 100%; padding: 10px; border: 1px solid #c5cedb; border-radius: 6px; font: inherit; background: white; }
input[type=file] { max-width: 100%; margin-top: 12px; } textarea { resize: vertical; }
input:focus-visible, select:focus-visible, textarea:focus-visible, button:focus-visible { outline: 2px solid #3370ff; outline-offset: 2px; }
.recent { margin-top: 20px; } ul { padding: 0; list-style: none; } li { margin-bottom: 10px; } li button { color: #285ac2; cursor: pointer; background: none; border: 0; text-align: left; line-height: 1.6; }
.messages { max-height: 550px; overflow: auto; } article { padding: 14px; margin-bottom: 14px; background: #f4f7fc; border-radius: 8px; } article.user { background: #eef5ff; }
article p, .report p { white-space: pre-wrap; line-height: 1.8; overflow-wrap: anywhere; } .answer-form { margin-top: 18px; } .actions { display: flex; gap: 12px; flex-wrap: wrap; } .report { border-top: 1px solid #dce3ed; margin-top: 20px; } .empty { color: #65748b; }
@media (max-width: 800px) { .interview-page { padding: 16px; } .interview-layout { grid-template-columns: 1fr; } header { align-items: start; } }
</style>
