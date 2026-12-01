// RuoYi-Vue3 src/plugins/modal.js confirm/prompt; Python Agent frozen-run API contract.
import { ElMessageBox } from 'element-plus'

export async function resolveAgentInteraction(result, api, dialogs = ElMessageBox) {
    while (result.status === 'action_required' || result.status === 'input_required') {
        try {
            if (result.status === 'action_required') {
                const approval = result.approval
                await dialogs.confirm(`即将执行：${approval.tool}\n${JSON.stringify(approval.arguments, null, 2)}`, '操作确认', {
                    confirmButtonText: '确认执行', cancelButtonText: '取消任务', type: 'warning'
                })
                result = (await api.confirmApproval(result.runId, approval.token)).data
            } else {
                const request = result.inputRequest
                const { value } = await dialogs.prompt(request.question + (request.tool === 'user.ask' ? '' : '\n参数请填写 JSON 对象'), '补充任务信息', {
                    confirmButtonText: '继续', cancelButtonText: '取消任务', inputType: 'textarea'
                })
                const input = request.tool !== 'user.ask' || value.trim().startsWith('{') ? JSON.parse(value) : value
                result = (await api.resumeWithInput(result.runId, input)).data
            }
        } catch (error) {
            if (error === 'cancel' || error === 'close') return (await api.cancelTask(result.runId)).data
            throw error
        }
    }
    if (result.status === 'failed' || result.status === 'authentication_required') throw new Error(result.error || '任务需要重新登录授权')
    return result
}
