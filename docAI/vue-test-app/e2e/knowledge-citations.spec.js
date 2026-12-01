// Dify citation view: expose trusted document/version/segment evidence with escaped text.
import { test, expect } from '@playwright/test'

test('knowledge answer shows numbered source excerpts and opens the authorized document route', async ({ page }) => {
    await page.addInitScript(() => localStorage.setItem('accessToken', 'offline-browser-token'))
    const source = { position: 1, documentId: 'doc-7', version: 2, chunk: 0, contentHash: 'verified-content-hash', content: '<script>window.sourceExecuted=true</script>实际授权的文档片段' }
    const snapshot = { runId: 'agent-citation', traceId: 'agent-citation', status: 'success', task: '知识问答',
        toolResults: [{ stepId: 'query', toolName: 'knowledge.query', data: { answer: '根据来源 [1]，使用两级缓存。', sources: [source], matches: [source] } }] }
    await page.route('http://127.0.0.1:15173/api/**', route => {
        const path = new URL(route.request().url()).pathname
        let data = {}
        if (path.endsWith('/workbench/overview')) data = { tools: [], tasks: [] }
        else if (path.endsWith('/agent/execute')) data = { jobId: 'agent-citation' }
        else if (path.endsWith('/events')) return route.fulfill({ contentType: 'text/event-stream', body: 'event: success\ndata: {"status":"success"}\n\n' })
        else if (path.endsWith('/jobs/agent-citation')) data = { status: 'success', result: snapshot }
        return route.fulfill({ json: { code: 200, data } })
    })
    await page.goto('/agent-workbench')
    await page.getByPlaceholder('例如：帮我把刚才的会议纪要总结一下，然后生成一份PPT存到本地...').fill('知识问答')
    await page.getByRole('button', { name: '立即执行' }).click()
    const citations = page.getByRole('region', { name: '知识库回答与来源' })
    await expect(citations).toContainText('根据来源 [1]，使用两级缓存。')
    await expect(citations).toContainText('检索版本 2')
    await expect(citations).toContainText('verified-content-hash')
    await expect(citations.getByRole('link', { name: '查看文档（当前版本）' })).toHaveAttribute('href', '/editor/doc-7')
    expect(await page.evaluate(() => window.sourceExecuted)).toBeUndefined()
})
