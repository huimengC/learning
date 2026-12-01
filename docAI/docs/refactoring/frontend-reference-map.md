# Vue 实际参考映射

已读取 Dify@3358a6858e1220c50809f8bfbf4b85fbd01cb500 `web/service/event-stream.ts`、`web/app/components/base/svg-gallery/index.tsx#SVGRenderer`，Azure/fetch-event-source@2.0.1 `src/fetch.ts`，RuoYi-Vue3 `src/plugins/modal.js`、`vite.config.js`，Microsoft/playwright@v1.65.1 `tests/page/page-route.spec.ts`，cure53/DOMPurify@3.5.0 README 的 sanitize 用法及 MDN/content `files/en-us/web/html/reference/elements/iframe/index.md` 的 sandbox 规则。

| 文件 | 参考/适配 | 未采用及原因 |
| --- | --- | --- |
| src/api/agent.js | Dify/fetch-event-source 认证 SSE、终态读取、原 run 续接/取消/冻结审批 | 断流不重新提交任务，不用无 Bearer 的原生 EventSource |
| src/api/asyncJob.js、asyncJob.test.mjs | Dify 流订阅与权威状态；单次提交契约 | 保留旧轮询用户，不产生重复任务 |
| src/api/ai.js | 已迁移的真实 Python 知识 API和原 Java 普通文本契约 | 去除客户端用户ID传参和已删除 Java 索引路径 |
| src/utils/agentInteraction.js、agentInteraction.test.mjs | RuoYi modal.confirm/prompt | 三个入口统一输入/审批/取消；不编辑审批实参、不二次创建任务 |
| src/views/agent/AgentWorkbench.vue | 现有工作台+Dify 事件回调 | 真正风险等级、状态、输入续接；失败/过期授权不提示完成 |
| src/views/components/GlobalAiAssistant.vue | 上述交互与现有对话 API | 真实服务端对话ID；移除默认用户1、临时ID、伪造模型列表和旧审批参数改写 |
| src/views/editor/EditorView.vue | 同上+Python frontend-document-write 原协议、Dify SVGRenderer DOMPurify.sanitize | 前端补丁未保存明确显示；删除伪造关键词/统计/分段/默认模型回复；原文和模型 HTML 插入前清洗 |
| src/utils/sanitizeHtml.js | Dify SVGRenderer 的 DOMPurify.sanitize(content) | 直接复用库，不手写 HTML 正则清洗器，不移植 React/SVG 绘图库 |
| src/views/dashboard/PptRuntime.vue | MDN iframe sandbox | 演示脚本在 opaque origin 内运行，允许脚本渲染但不赋予 same-origin；不覆盖宿主document、不读取本地凭据 |
| vite.config.js | RuoYi 单一 Gateway 代理 | /api/ai 不再绕过 Gateway 访问旧 Java Agent |
| playwright.config.js、e2e/agent-workbench.spec.js、e2e/generated-html.spec.js | 官方 page.route/route.fulfill/locator | 真浏览器验证原任务续接、冻结审批、失败展示、HTML清洗和PPT origin边界；网络替身不冒充真实模型 |
| package.json、package-lock.json | 对应已读取库的实际依赖与运行方式 | 固定 fetch-event-source2.0.1、Playwright1.65.1、DOMPurify3.5.0，保留原 Vue/Vite 工程，不换 UI 框架 |
| .gitignore | Dify 本地依赖、secrets、测试产物排除模式 | Playwright报告、私钥、.env、node_modules不交付 |

本表 src/ 路径均相对于 vue-test-app。浏览器新增安全用例先失败后通过，最终4项通过；Node7项通过、Vite构建成功。保留现有大 bundle 警告，没有为了调低警告阈值隐藏构建体积。
