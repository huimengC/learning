# 简历模拟面试

入口为 `/interview`，首页和 Agent 工作台均有链接。使用同一套登录身份和已配置的模型；简历会发送给你配置的模型服务用于提问和点评。本轮按用户决定没有配置在线模型密钥，验证使用明确的离线模型端点。

1. 登录后选择已有简历文档，或上传 PDF、Word、TXT。上传经原文件服务保存，再由 Java 文档服务解析为本人文档；没有可读取正文的扫描件不会生成虚构面试。
2. 输入目标岗位、可选岗位描述和题数（1–10，默认5），开始面试。面试官根据简历真实项目提出开放性问题。
3. 每次提交自己的回答，服务返回点评和下一题。最近面试列表可继续本人会话，刷新页面不会创建新面试。
4. 达到题数后生成报告，也可选择“结束并生成报告”。报告依据实际问答；未回答部分应明确缺少证据。已完成会话不再接受回答。

API：`POST/GET /api/v1/agent/interviews`；`GET /api/v1/agent/interviews/{interviewId}`；`POST .../{interviewId}/answers`（answer/questionNumber）；`POST .../{interviewId}/report`。输入不接受客户端userId，均使用Bearer身份，要求agent:run、document:read、text:use。参数及状态见 [实际OpenAPI](../api/agent-openapi.json)。

Agent工具：`interview.start`、`interview.answer`、`interview.get`、`interview.list`、`interview.report`。普通自然语言Agent也能使用这些工具；答案必须来自用户的实际回答。直接页面每次提交都带服务端当前题号，重复旧题号返回409并保持当前进度。

会话保存在本项目Redis的独立interview命名空间，按Core默认7天有效期续期；不会出现在普通聊天历史接口。会话不另存整份简历正文，读取/续答仍由Java验证简历权限。进行中的简历版本变化会拒绝续答，需要基于新版本开始。模型错误不会推进题号；并发提交与过期锁的旧写入受到原子所有权校验保护。

当前支持文本模拟面试，不包含语音/视频、OCR、真实招聘结论或线上评分准确性保证。原始官方示例和逐文件适配见 [参考映射](../refactoring/agent-enrichment-20261201.md)。
