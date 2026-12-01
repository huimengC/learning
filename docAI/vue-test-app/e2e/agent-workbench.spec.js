// microsoft/playwright tests/page/page-route.spec.ts route.fulfill + real browser assertions.
import { test, expect } from '@playwright/test'

test('input continuation preserves the run and requires approval of frozen arguments', async ({ page }) => {
    let stage = 'input_required'
    const submissions = []
    const resumes = []
    const runId = 'agent-offline-browser'
    const snapshot = () => ({ runId, traceId: runId, status: stage, task: '删除文档', result: {}, toolResults: [],
        ...(stage === 'input_required' ? { inputRequest: { question: '请提供 documentId', tool: 'file.delete' } } : {}),
        ...(stage === 'action_required' ? { approvalToken: 'bound-token', approval: { token: 'bound-token', tool: 'file.delete', arguments: { documentId: 'owned-document' } } } : {}) })
    await page.addInitScript(() => localStorage.setItem('accessToken', 'offline-browser-token'))
    await page.route('http://127.0.0.1:15173/api/**', async route => {
        const request = route.request()
        const path = new URL(request.url()).pathname
        const result = data => route.fulfill({ json: { code: 200, data } })
        if (path === '/api/ai/agent/workbench/overview') return result({ tools: [{ name: 'file.delete', risk_level: 'DESTRUCTIVE', description: '删除本人文档' }], tasks: [] })
        if (path === '/api/ai/async/agent/execute') {
            submissions.push(request.postDataJSON())
            return result({ jobId: runId })
        }
        if (path.endsWith('/events')) return route.fulfill({ contentType: 'text/event-stream', body: `event: ${stage}\ndata: ${JSON.stringify({ status: stage })}\n\n` })
        if (path === `/api/ai/async/jobs/${runId}`) return result({ status: 'success', result: snapshot() })
        if (path === `/api/v1/agent/runs/${runId}/resume`) {
            const body = request.postDataJSON()
            resumes.push(body)
            stage = body.input ? 'action_required' : 'success'
            return result(snapshot())
        }
        if (path.startsWith('/api/ai/aiops/')) return result({})
        return route.fulfill({ status: 404, json: { message: 'Unexpected test route: ' + path } })
    })
    await page.goto('/agent-workbench')
    await expect(page.getByText('DESTRUCTIVE', { exact: true })).toBeVisible()
    await page.getByPlaceholder('例如：帮我把刚才的会议纪要总结一下，然后生成一份PPT存到本地...').fill('删除文档')
    await page.getByRole('button', { name: '立即执行' }).click()
    await expect(page.getByText('请提供 documentId', { exact: true })).toBeVisible()
    await page.getByPlaceholder('补充请求的信息；参数请填写 JSON，例如 {"id": 1}').fill('{"documentId":"owned-document"}')
    await page.getByRole('button', { name: '补充信息并继续' }).click()
    await expect(page.getByText('待确认操作：file.delete', { exact: true })).toBeVisible()
    await expect(page.locator('pre').filter({ hasText: 'owned-document' }).first()).toBeVisible()
    await page.getByRole('button', { name: '确认继续', exact: true }).click()
    await expect(page.getByText('任务已完成', { exact: true })).toBeVisible()
    expect(submissions).toHaveLength(1)
    expect(resumes).toEqual([{ input: { documentId: 'owned-document' } }, { token: 'bound-token', approved: true }])
})

test('a failed task displays its error without a generated fallback answer', async ({ page }) => {
    await page.addInitScript(() => localStorage.setItem('accessToken', 'offline-browser-token'))
    await page.route('http://127.0.0.1:15173/api/**', route => {
        const path = new URL(route.request().url()).pathname
        let data = {}
        if (path.endsWith('/workbench/overview')) data = { tools: [], tasks: [] }
        else if (path.endsWith('/agent/execute')) data = { jobId: 'agent-failed' }
        else if (path.endsWith('/events')) return route.fulfill({ contentType: 'text/event-stream', body: 'event: failed\ndata: {"status":"failed"}\n\n' })
        else if (path.endsWith('/jobs/agent-failed')) data = { status: 'failed', error: 'offline provider unavailable' }
        return route.fulfill({ json: { code: 200, data } })
    })
    await page.goto('/agent-workbench')
    await page.getByPlaceholder('例如：帮我把刚才的会议纪要总结一下，然后生成一份PPT存到本地...').fill('分析文档')
    await page.getByRole('button', { name: '立即执行' }).click()
    await expect(page.getByText('offline provider unavailable', { exact: true })).toBeVisible()
    await expect(page.getByText('任务执行完成', { exact: true })).toHaveCount(0)
})
