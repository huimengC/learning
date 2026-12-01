import request from '../utils/request'
import { createAsyncJobRunner } from './asyncJob.js'
import { fetchEventSource } from '@microsoft/fetch-event-source'

const wrapResult = (data) => ({ code: 200, message: 'success', data })
const getAsyncJob = (jobId) => request.get(`/ai/async/jobs/${jobId}`)
const runAgentJob = (submit, onEvent) => createAsyncJobRunner({
    submit,
    getJob: getAsyncJob,
    subscribe: async (jobId, timeoutMs) => {
        onEvent?.({ event: 'queued', data: { runId: jobId } })
        await fetchEventSource(`/api/v1/agent/runs/${encodeURIComponent(jobId)}/events`, {
            headers: { Authorization: `Bearer ${localStorage.getItem('accessToken') || ''}` },
            signal: AbortSignal.timeout(timeoutMs),
            openWhenHidden: true,
            async onopen(response) {
                if (!response.ok || !response.headers.get('content-type')?.includes('text/event-stream')) {
                    throw new Error(`任务事件连接失败 (${response.status})`)
                }
            },
            onmessage(message) {
                if (message.data) onEvent?.({ event: message.event, data: JSON.parse(message.data) })
            },
            onerror(error) { throw error }
        })
    },
    timeoutMs: 300000
}).runAsyncJob().then(wrapResult)

export const agentApi = {
    // 获取工作台总览（包含工具列表、任务数等）
    getOverview: () => request.get('/ai/agent/workbench/overview'),

    // 获取工具 Schema 列表
    getTools: () => request.get('/ai/agent/tools'),

    // 执行 Agent 任务（核心交互）
    executeTask: (data, onEvent) => runAgentJob(() => request.post('/ai/async/agent/execute', data), onEvent),

    resumeWithInput: (runId, input, onEvent) => runAgentJob(async () => {
        const response = await request.post(`/v1/agent/runs/${encodeURIComponent(runId)}/resume`, { input })
        return { data: { jobId: response.data.runId } }
    }, onEvent),

    cancelTask: (runId) => request.post(`/v1/agent/runs/${encodeURIComponent(runId)}/cancel`),

    executeTaskSync: (data) => request.post('/ai/agent/execute', data),

    // 查询单个任务快照
    getTaskHistory: (traceId) => request.get(`/ai/agent/tasks/${traceId}`),

    // 审批危险操作：确认继续
    confirmApproval: (runId, token, onEvent) => runAgentJob(async () => {
        const response = await request.post(`/v1/agent/runs/${encodeURIComponent(runId)}/resume`, { token, approved: true })
        return { data: { jobId: response.data.runId } }
    }, onEvent),

    // 审批危险操作：取消
    cancelApproval: (token) => request.post(`/ai/agent/approvals/${token}/cancel`),

    // 列出任务历史
    listTasks: () => request.get('/ai/agent/tasks')
}
