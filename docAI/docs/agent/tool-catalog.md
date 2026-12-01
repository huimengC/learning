# docAI 实际工具清单

基础37个，启用知识库后39个，均包含user.ask。以下由当前catalog和interview注册定义导出，实际可见性取决于用户scope/role及配置。

| 工具 | 功能 | scope | 风险 | 冻结审批 |
| --- | --- | --- | --- | --- |
| user.ask | Ask the authenticated user for missing business information | agent:run | READ | 无需 |
| document.search | 搜索有权访问的文档 | document:read | READ | 无需 |
| document.get | 读取真实文档或历史版本 | document:read | READ | 无需 |
| document.metadata | 读取真实文档或历史版本 | document:read | READ | 无需 |
| document.content.read | 读取真实文档或历史版本 | document:read | READ | 无需 |
| document.version.list | 读取真实文档或历史版本 | document:read | READ | 无需 |
| document.create | 确认后创建空文档或从已有授权fileId导入；正文后续通过编辑器保存 | document:write | WRITE | 需要 |
| document.metadata.update | 确认后修改标题、分类或标签，不写正文 | document:write | WRITE | 需要 |
| document.version.restore | 确认后恢复指定文档历史版本，会修改当前正文 | document:write | DESTRUCTIVE | 需要 |
| document.comment.list | 读取有权访问文档的评论或回复 | document:read | READ | 无需 |
| document.comment.get | 读取有权访问文档的评论或回复 | document:read | READ | 无需 |
| document.comment.replies | 读取有权访问文档的评论或回复 | document:read | READ | 无需 |
| document.comment.create | 确认后添加评论或回复已有parentId评论 | document:write | WRITE | 需要 |
| document.comment.delete | 确认后删除本人评论，Java再次校验归属 | document:write | DESTRUCTIVE | 需要 |
| document.annotation.list | 读取文档批注，可按批注ID或行号查询 | document:read | READ | 无需 |
| document.annotation.get | 读取文档批注，可按批注ID或行号查询 | document:read | READ | 无需 |
| document.annotation.by_line | 读取文档批注，可按批注ID或行号查询 | document:read | READ | 无需 |
| document.annotation.create | 确认后添加文档批注，位置由实际行号和偏移指定 | document:write | WRITE | 需要 |
| document.annotation.update | 确认后修改本人批注的内容、类型和颜色 | document:write | WRITE | 需要 |
| document.annotation.delete | 确认后删除本人批注 | document:write | DESTRUCTIVE | 需要 |
| interview.start | 根据已上传且有权限读取的简历文档开始模拟面试，返回interviewId和第一题 | agent:run, document:read, text:use | WRITE | 无需 |
| interview.answer | 提交当前题号和用户实际回答，获取点评及下一题；不要替用户编造回答 | agent:run, document:read, text:use | WRITE | 无需 |
| interview.get | 读取本人模拟面试进度与实际问答历史 | agent:run, document:read, text:use | READ | 无需 |
| interview.report | 结束本人模拟面试，依据实际回答生成报告；已结束时返回原报告 | agent:run, document:read, text:use | WRITE | 无需 |
| interview.list | 列出本人最近的模拟面试 | agent:run, document:read, text:use | READ | 无需 |
| text.summarize | 总结文本 | text:use | READ | 无需 |
| text.analyze | 统计文本 | text:use | READ | 无需 |
| text.keywords | 提取关键词 | text:use | READ | 无需 |
| text.correct | 按要求润色或纠正文稿 | text:use | READ | 无需 |
| file.download_url | 获取已授权文件下载地址 | file:read | READ | 无需 |
| file.restore | 管理员确认后从回收站恢复 | file:write | DESTRUCTIVE | 需要 |
| file.version.list | 查询文件历史版本 | file:read | READ | 无需 |
| file.version.switch | 管理员确认后切换文件版本 | file:write | DESTRUCTIVE | 需要 |
| recycle.list | 查看有权访问的回收站 | file:read | READ | 无需 |
| file.delete | 确认后删除本人有权管理的文档或文件 | file:write | DESTRUCTIVE | 需要 |
| document.write_patch | 生成前端编辑补丁，不保存文件；由用户编辑器保存 | document:write | WRITE | 无需 |
| html.ppt.generate | 按大纲生成HTML演示文稿 | text:use | READ | 无需 |
| knowledge.search | 按用户和知识库检索，返回前Java再次授权 | knowledge:read | READ | 无需 |
| knowledge.query | 基于有权访问的文档片段回答，返回编号来源、文档ID、版本和片段；无来源不生成回答 | knowledge:read | READ | 无需 |

knowledge.search/query 仅在 ENABLE_KNOWLEDGE=true 且依赖配置齐备后注册。search返回授权片段；query在片段基础上回答并返回编号sources（文档ID/version/chunk/contentHash/content）。无来源时不生成回答。工作台按真实来源展示，不把模型自报的引用当资源证据；原文链接打开当前文档，返回片段与检索版本用于追溯。

文档创建/元信息更新/历史恢复/评论/批注写入走Java且先冻结审批。正文仍由document.write_patch交编辑器保存。interview工具只修改本人私有练习会话，不写简历或业务文档；直接页面用户可逐题回答，功能说明见[面试指南](interview-guide.md)。

任务/索引管理仍为独立受鉴权API：task.create/status对应POST /api/v1/agent/runs及GET /api/v1/agent/runs/{run_id}；knowledge.index/status对应POST /api/v1/knowledge/index及GET /api/ai/agent/knowledge/jobs/{job_id}。没有递归创建自身任务的模型工具。

原有file.restore/file.version.switch还要求admin角色。source/schema/固定HTTP目标见agent-service/app/tools/catalog.py和app/interview.py；未知Java输出保留Dify ToolEntity空schema，不编造字段。逐文件参考见[增强映射](../refactoring/agent-enrichment-20261201.md)。
