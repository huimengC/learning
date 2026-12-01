// Dify interviewer + RuoYi Vue3 form/upload; Playwright page-route fixtures.
import { test, expect } from '@playwright/test'

test('uploaded resume starts a persistent interview and user answers produce a report', async ({ page }) => {
    let session = null
    const answers = []
    await page.addInitScript(() => localStorage.setItem('accessToken', 'offline-interview-token'))
    await page.route('http://127.0.0.1:15173/api/**', async route => {
        const request = route.request()
        const path = new URL(request.url()).pathname
        const ok = data => route.fulfill({ json: { code: 200, data } })
        if (path === '/api/documents/search') return ok([])
        if (path === '/api/files/upload') {
            expect(request.headers()['authorization']).toBe('Bearer offline-interview-token')
            expect(request.postDataBuffer().toString()).toContain('resume.txt')
            return ok({ fileId: 'uploaded-resume' })
        }
        if (path === '/api/documents' && request.method() === 'POST') {
            expect(request.postDataJSON().fileId).toBe('uploaded-resume')
            return ok({ id: 'resume-document', title: 'resume.txt' })
        }
        if (path === '/api/v1/agent/interviews' && request.method() === 'POST') {
            expect(request.postDataJSON()).toMatchObject({ resumeDocumentId: 'resume-document', targetRole: 'Java开发', maxQuestions: 2 })
            session = { interviewId: 'interview-7', targetRole: 'Java开发', status: 'in_progress', asked: 1, answered: 0, maxQuestions: 2,
                resumeDocumentId: 'resume-document', resumeVersion: 1, report: '', messages: [{ role: 'assistant', content: '请介绍简历中的缓存项目。' }] }
            return ok(session)
        }
        if (path === '/api/v1/agent/interviews') return ok(session ? [session] : [])
        if (path.endsWith('/answers')) {
            const body = request.postDataJSON()
            answers.push(body)
            session.messages.push({ role: 'user', content: body.answer })
            session.answered++
            if (session.answered === 1) {
                session.asked = 2
                session.messages.push({ role: 'assistant', content: '请解释缓存失效后的恢复策略。' })
            } else {
                session.status = 'completed'
                session.report = '面试报告：能结合实际项目说明方案，建议补充故障恢复指标。'
                session.messages.push({ role: 'assistant', content: session.report })
            }
            return ok(session)
        }
        if (path === '/api/v1/agent/interviews/interview-7') return ok(session)
        return route.fulfill({ status: 404, json: { detail: path } })
    })
    await page.goto('/interview')
    await page.getByLabel('上传简历').setInputFiles({ name: 'resume.txt', mimeType: 'text/plain', buffer: Buffer.from('Java cache project resume') })
    await expect(page.getByLabel('简历文档')).toHaveValue('resume-document')
    await page.getByLabel('目标岗位').fill('Java开发')
    await page.getByLabel('面试题数').fill('2')
    await page.getByRole('button', { name: '开始模拟面试', exact: true }).click()
    await expect(page.getByRole('log')).toContainText('请介绍简历中的缓存项目。')
    await page.getByLabel('你的回答').fill('我实现了本地与Redis两级缓存。')
    await page.getByRole('button', { name: '提交回答', exact: true }).click()
    await expect(page.getByRole('log')).toContainText('请解释缓存失效后的恢复策略。')
    await page.reload()
    await page.getByRole('button', { name: 'Java开发 · 进行中' }).click()
    await expect(page.getByRole('log')).toContainText('我实现了本地与Redis两级缓存。')
    await page.getByLabel('你的回答').fill('通过持久事件恢复并验证幂等。')
    await page.getByRole('button', { name: '提交回答', exact: true }).click()
    await expect(page.getByTestId('interview-report')).toContainText('建议补充故障恢复指标')
    expect(answers.map(item => item.questionNumber)).toEqual([1, 2])
    await expect(page.getByLabel('你的回答')).toHaveCount(0)
})

test('a failed resume interview displays the error and does not invent questions', async ({ page }) => {
    await page.addInitScript(() => localStorage.setItem('accessToken', 'offline-interview-token'))
    await page.route('http://127.0.0.1:15173/api/**', route => {
        const path = new URL(route.request().url()).pathname
        if (path === '/api/documents/search') return route.fulfill({ json: { code: 200, data: [{ id: 'd7', title: '我的简历' }] } })
        if (route.request().method() === 'POST') return route.fulfill({ status: 403, json: { detail: '简历文档权限已失效' } })
        return route.fulfill({ json: { code: 200, data: [] } })
    })
    await page.goto('/interview')
    await page.getByLabel('简历文档').selectOption('d7')
    await page.getByLabel('目标岗位').fill('Java开发')
    await page.getByRole('button', { name: '开始模拟面试', exact: true }).click()
    await expect(page.getByRole('alert').filter({ hasText: '简历文档权限已失效' })).toBeVisible()
    await expect(page.getByRole('log')).toHaveCount(0)
})
