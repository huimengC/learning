// Dify SVGRenderer DOMPurify.sanitize + MDN iframe sandbox origin isolation.
import { test, expect } from '@playwright/test'

test('generated editor HTML keeps formatting and removes executable attributes', async ({ page }) => {
    await page.addInitScript(() => localStorage.setItem('accessToken', 'offline-browser-token'))
    await page.goto('/ppt-runtime')
    const clean = await page.evaluate(async () => {
        const { sanitizeHtml } = await import('/src/utils/sanitizeHtml.js')
        return sanitizeHtml('<p><b>正文</b></p><img src="x" onerror="window.injection=true"><a href="javascript:alert(1)">链接</a><script>window.injection=true</script>')
    })
    expect(clean).toContain('<b>正文</b>')
    expect(clean).not.toMatch(/onerror|javascript:|<script/i)
})

test('PPT scripts run only inside an isolated origin and cannot read the application token', async ({ page }) => {
    await page.addInitScript(() => {
        localStorage.setItem('accessToken', 'offline-browser-token')
        sessionStorage.setItem('temp_ppt_render_source', `<html><body><h1>离线预览</h1><script>
            try { parent.localStorage.setItem('preview-leak', parent.localStorage.getItem('accessToken')); document.body.dataset.boundary='escaped' }
            catch { document.body.dataset.boundary='blocked' }
        </script></body></html>`)
    })
    await page.goto('/ppt-runtime')
    await expect(page.getByTitle('PPT 预览')).toHaveAttribute('sandbox', 'allow-scripts')
    await expect(page.frameLocator('iframe').locator('body')).toHaveAttribute('data-boundary', 'blocked')
    expect(await page.evaluate(() => localStorage.getItem('preview-leak'))).toBeNull()
})
