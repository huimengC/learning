# CI 参考与验证范围

工作流 `.github/workflows/maven-baseline.yml` 参考 yudao-cloud 固定版本 `.github/workflows/maven.yml` 的 Maven 构建，以及 Dify@3358a6858e1220c50809f8bfbf4b85fbd01cb500 `.github/workflows/api-tests.yml` 的只读权限、固定 checkout、setup-uv 和 Python 测试模式；前端 Node action 来源为同版本 `.github/actions/setup-web/action.yml`。

适配：Java 21 从 POM 解析，测试专用 MySQL/Redis/RabbitMQ 作为每次作业独立服务；Python 安装本项目携带的 Core wheel，在真实 Redis 8 上验证检查点。docAI 增加 Node 单测、Playwright Chromium 与 Vite 构建。所有明文测试密码仅用于临时作业服务。不会使用生产凭据、调用在线模型或自动发布。

不采用上游 Depot runner、分片、私有模型、Codecov 和完整 pnpm/Vite+ 工具链，本项目使用 GitHub runner 与现有 npm。工作流已在本机做 YAML 解析与对应命令验证，未推送 GitHub，不能声称 Actions 已实际运行。hm 的完整 Java 业务联调用例仍需要专门的 Java 应用测试夹具，CI 未冒充该联调。
