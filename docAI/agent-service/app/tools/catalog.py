"""Adapted: Dify ToolManager/provider schemas, official Jina plugin; existing Java APIs."""

import hashlib
import json

import httpx
from learning_agent.knowledge import Embeddings, KnowledgeService, Reranker
from learning_agent.schemas import ToolDefinition
from learning_agent.store import RunStore
from learning_agent.tools import HttpTool, ToolContext, ToolRegistry
from qdrant_client import QdrantClient

from app.interview import InterviewService, register_interview_tools


def schema(properties, required=()):
    return {
        "type": "object",
        "properties": properties,
        "required": list(required),
        "additionalProperties": False,
    }


def create_catalog(settings, clients, model, extensions=None, *, lazy_knowledge=False):
    registry = ToolRegistry()
    secret = settings.java_service_token.get_secret_value()
    string = {"type": "string", "minLength": 1}
    integer = {"type": "integer", "minimum": 1}

    def register(
        name,
        description,
        service,
        method,
        path,
        properties,
        required=(),
        scope="document:read",
        confirm=False,
        roles=(),
        path_keys=(),
        risk=None,
    ):
        registry.register(
            ToolDefinition(
                name=name,
                description=description,
                input_schema=schema(properties, required),
                required_scopes=[scope],
                requires_confirmation=confirm,
                risk_level=risk or ("DESTRUCTIVE" if confirm else "READ"),
                required_roles=list(roles),
                idempotent=method in {"GET", "DELETE"},
            ),
            HttpTool(clients[service], method, path, secret, path_keys=path_keys),
        )

    register(
        "document.search",
        "搜索有权访问的文档",
        "document",
        "GET",
        "/api/documents/search",
        {"keyword": string, "category": string},
    )
    for name, suffix in (
        ("document.get", ""),
        ("document.metadata", "/metadata"),
        ("document.content.read", ""),
        ("document.version.list", "/versions"),
    ):
        register(
            name,
            "读取真实文档或历史版本",
            "document",
            "GET",
            "/api/documents/{documentId}" + suffix,
            {"documentId": string},
            ("documentId",),
            path_keys=("documentId",),
        )
    tags = {"type": "array", "items": string}
    register(
        "document.create",
        "确认后创建空文档或从已有授权fileId导入；正文后续通过编辑器保存",
        "document",
        "POST",
        "/api/documents",
        {"title": string, "fileId": string, "category": string, "tags": tags},
        ("title",),
        scope="document:write",
        confirm=True,
        risk="WRITE",
    )
    metadata_schema = schema(
        {
            "documentId": string,
            "title": string,
            "category": {"type": "string"},
            "tags": tags,
            "changeLog": string,
        },
        ("documentId",),
    )
    metadata_schema["anyOf"] = [{"required": [field]} for field in ("title", "category", "tags")]
    registry.register(
        ToolDefinition(
            name="document.metadata.update",
            description="确认后修改标题、分类或标签，不写正文",
            input_schema=metadata_schema,
            required_scopes=["document:write"],
            risk_level="WRITE",
            requires_confirmation=True,
            idempotent=False,
        ),
        HttpTool(
            clients["document"],
            "PUT",
            "/api/documents/{documentId}",
            secret,
            path_keys=("documentId",),
        ),
    )
    register(
        "document.version.restore",
        "确认后恢复指定文档历史版本，会修改当前正文",
        "document",
        "POST",
        "/api/documents/{documentId}/restore/{versionNumber}",
        {"documentId": string, "versionNumber": integer},
        ("documentId", "versionNumber"),
        scope="document:write",
        confirm=True,
        path_keys=("documentId", "versionNumber"),
    )
    for name, suffix, properties, required in (
        ("document.comment.list", "", {}, ()),
        ("document.comment.get", "/{commentId}", {"commentId": string}, ("commentId",)),
        (
            "document.comment.replies",
            "/{commentId}/replies",
            {"commentId": string},
            ("commentId",),
        ),
    ):
        register(
            name,
            "读取有权访问文档的评论或回复",
            "document",
            "GET",
            "/api/documents/{documentId}/comments" + suffix,
            {"documentId": string, **properties},
            ("documentId",) + required,
            path_keys=("documentId",) + required,
        )
    register(
        "document.comment.create",
        "确认后添加评论或回复已有parentId评论",
        "document",
        "POST",
        "/api/documents/{documentId}/comments",
        {"documentId": string, "content": string, "parentId": string},
        ("documentId", "content"),
        scope="document:write",
        confirm=True,
        path_keys=("documentId",),
        risk="WRITE",
    )
    register(
        "document.comment.delete",
        "确认后删除本人评论，Java再次校验归属",
        "document",
        "DELETE",
        "/api/documents/{documentId}/comments/{commentId}",
        {"documentId": string, "commentId": string},
        ("documentId", "commentId"),
        scope="document:write",
        confirm=True,
        path_keys=("documentId", "commentId"),
    )
    offset = {"type": "integer", "minimum": 0}
    annotation_type = {"enum": ["highlight", "comment", "note"]}
    annotation_properties = {
        "documentId": string,
        "content": string,
        "annotationType": annotation_type,
        "color": string,
    }
    for name, suffix, properties, keys in (
        ("document.annotation.list", "", {}, ()),
        (
            "document.annotation.get",
            "/{annotationId}",
            {"annotationId": string},
            ("annotationId",),
        ),
        (
            "document.annotation.by_line",
            "/line/{lineNumber}",
            {"lineNumber": offset},
            ("lineNumber",),
        ),
    ):
        register(
            name,
            "读取文档批注，可按批注ID或行号查询",
            "document",
            "GET",
            "/api/documents/{documentId}/annotations" + suffix,
            {"documentId": string, **properties},
            ("documentId",) + keys,
            path_keys=("documentId",) + keys,
        )
    register(
        "document.annotation.create",
        "确认后添加文档批注，位置由实际行号和偏移指定",
        "document",
        "POST",
        "/api/documents/{documentId}/annotations",
        {
            **annotation_properties,
            "lineNumber": offset,
            "startOffset": offset,
            "endOffset": offset,
        },
        ("documentId", "content"),
        scope="document:write",
        confirm=True,
        path_keys=("documentId",),
        risk="WRITE",
    )
    register(
        "document.annotation.update",
        "确认后修改本人批注的内容、类型和颜色",
        "document",
        "PUT",
        "/api/documents/{documentId}/annotations/{annotationId}",
        {**annotation_properties, "annotationId": string},
        ("documentId", "annotationId", "content"),
        scope="document:write",
        confirm=True,
        path_keys=("documentId", "annotationId"),
        risk="WRITE",
    )
    register(
        "document.annotation.delete",
        "确认后删除本人批注",
        "document",
        "DELETE",
        "/api/documents/{documentId}/annotations/{annotationId}",
        {"documentId": string, "annotationId": string},
        ("documentId", "annotationId"),
        scope="document:write",
        confirm=True,
        path_keys=("documentId", "annotationId"),
    )
    read = HttpTool(
        clients["document"],
        "GET",
        "/api/documents/{documentId}",
        secret,
        path_keys=("documentId",),
    )
    metadata = HttpTool(
        clients["document"],
        "GET",
        "/api/documents/{documentId}/metadata",
        secret,
        path_keys=("documentId",),
    )

    def read_metadata(principal, document_id):
        return metadata(
            ToolContext(principal, "knowledge", "authorization"),
            {"documentId": document_id},
        )

    def read_document(principal, document_id):
        try:
            return read(
                ToolContext(principal, "knowledge", "authorization"),
                {"documentId": document_id},
            )
        except httpx.HTTPStatusError as exc:
            if exc.response.status_code in {403, 404}:
                raise PermissionError("Document access denied") from exc
            raise

    interview = InterviewService(RunStore(clients["redis"], settings.service_name), read_document, model)
    register_interview_tools(registry, interview)
    if extensions is not None:
        extensions["interview"] = interview
    register(
        "text.summarize",
        "总结文本",
        "java",
        "POST",
        "/api/ai/summarize",
        {"content": string, "maxLength": integer},
        ("content",),
        scope="text:use",
    )
    register(
        "text.analyze",
        "统计文本",
        "java",
        "POST",
        "/api/ai/analyze",
        {"content": string},
        ("content",),
        scope="text:use",
    )
    register(
        "text.keywords",
        "提取关键词",
        "java",
        "POST",
        "/api/ai/keywords",
        {"content": string, "count": integer},
        ("content",),
        scope="text:use",
    )
    registry.register(
        ToolDefinition(
            name="text.correct",
            description="按要求润色或纠正文稿",
            required_scopes=["text:use"],
            input_schema=schema({"content": string, "instruction": string}, ("content", "instruction")),
        ),
        lambda ctx, args: {
            "content": model.chat(
                [
                    {
                        "role": "system",
                        "content": "Edit the supplied text according to instruction; output edited text only.",
                    },
                    {
                        "role": "user",
                        "content": args["instruction"] + "\n\n" + args["content"],
                    },
                ]
            )
        },
    )
    register(
        "file.download_url",
        "获取已授权文件下载地址",
        "java",
        "GET",
        "/api/ai/download/url",
        {"objectName": string, "bucketName": string},
        ("objectName",),
        scope="file:read",
    )
    register(
        "file.restore",
        "管理员确认后从回收站恢复",
        "java",
        "POST",
        "/api/ai/files/restore",
        {"recycleId": string, "bucketName": string, "newObjectName": string},
        ("recycleId",),
        scope="file:write",
        confirm=True,
        roles=("admin",),
    )
    register(
        "file.version.list",
        "查询文件历史版本",
        "java",
        "GET",
        "/api/ai/files/versions",
        {"objectName": string, "bucketName": string},
        ("objectName",),
        scope="file:read",
    )
    register(
        "file.version.switch",
        "管理员确认后切换文件版本",
        "java",
        "POST",
        "/api/ai/files/versions/switch",
        {"objectName": string, "bucketName": string, "targetVersionId": string},
        ("objectName", "targetVersionId"),
        scope="file:write",
        confirm=True,
        roles=("admin",),
    )
    register(
        "recycle.list",
        "查看有权访问的回收站",
        "java",
        "GET",
        "/api/ai/recycle-bin",
        {"bucketName": string},
        scope="file:read",
    )

    def delete(ctx, args):
        if "documentId" in args:
            return HttpTool(
                clients["document"],
                "DELETE",
                "/api/documents/{documentId}",
                secret,
                path_keys=("documentId",),
            )(ctx, args)
        return HttpTool(
            clients["document"],
            "DELETE",
            "/api/files/{fileId}",
            secret,
            path_keys=("fileId",),
        )(ctx, args)

    delete_schema = schema({"documentId": string, "fileId": string})
    delete_schema["oneOf"] = [{"required": ["documentId"]}, {"required": ["fileId"]}]
    registry.register(
        ToolDefinition(
            name="file.delete",
            description="确认后删除本人有权管理的文档或文件",
            input_schema=delete_schema,
            required_scopes=["file:write"],
            risk_level="DESTRUCTIVE",
            requires_confirmation=True,
        ),
        delete,
    )

    def patch(ctx, args):
        if args.get("documentId"):
            read_document(ctx.principal, args["documentId"])
        return {
            "result": "frontend-document-write",
            "frontendAction": "apply-document-content",
            "requiresFrontendWrite": True,
            "persisted": False,
            "documentId": args.get("documentId", "current-editor"),
            "writeMode": args.get("writeMode", "append"),
            "content": args["content"],
            "contentFormat": args.get("contentFormat", "plain_text"),
            "changeLog": args.get("changeLog", "AI generated editor patch"),
            "selectionText": args.get("selectionText"),
            "insertAfterText": args.get("insertAfterText"),
        }

    patch_schema = schema(
        {
            "documentId": string,
            "content": string,
            "writeMode": {"enum": ["append", "overwrite", "replace-selection", "insert"]},
            "contentFormat": {"enum": ["plain_text", "html"]},
            "changeLog": string,
            "selectionText": string,
            "insertAfterText": string,
        },
        ("content",),
    )
    registry.register(
        ToolDefinition(
            name="document.write_patch",
            description="生成前端编辑补丁，不保存文件；由用户编辑器保存",
            input_schema=patch_schema,
            required_scopes=["document:write"],
            risk_level="WRITE",
        ),
        patch,
    )
    registry.register(
        ToolDefinition(
            name="html.ppt.generate",
            description="按大纲生成HTML演示文稿",
            required_scopes=["text:use"],
            input_schema=schema({"outline": string, "theme": string, "title": string}, ("outline",)),
        ),
        lambda ctx, args: {
            "htmlContent": model.chat(
                [
                    {
                        "role": "system",
                        "content": "Generate a standalone HTML slide deck. Output only HTML, no markdown fences. Never include scripts or external resources.",
                    },
                    {"role": "user", "content": str(args)},
                ]
            )
        },
    )
    knowledge = None
    if settings.enable_knowledge:
        if not settings.rerank_api_key.get_secret_value():
            raise ValueError("RERANK_API_KEY is required for knowledge reranking")

        def get_knowledge():
            """MCP 子进程只在知识工具被调用时加载模型和连接 Qdrant。"""
            nonlocal knowledge
            if knowledge is not None:
                return knowledge
            embeddings = Embeddings(
                model.client,
                settings.model_api_key.get_secret_value(),
                settings.embedding_model,
                settings.embedding_dimension,
                settings.sparse_model,
            )
            reranker = Reranker(
                httpx.Client(base_url=settings.rerank_base_url),
                settings.rerank_api_key.get_secret_value(),
                settings.rerank_model,
            )

            def mutation_lock(user, kb, doc):
                identity = hashlib.sha256(json.dumps([user, kb, doc]).encode()).hexdigest()
                return clients["redis"].lock(
                    settings.service_name + ":knowledge-lock:v1:" + identity,
                    timeout=600,
                    blocking_timeout=10,
                )

            knowledge = KnowledgeService(
                QdrantClient(
                    url=settings.qdrant_url,
                    api_key=settings.qdrant_api_key.get_secret_value() or None,
                ),
                embeddings,
                read_document,
                reranker,
                settings.embedding_dimension,
                read_metadata=read_metadata,
                mutation_lock=mutation_lock,
            )
            return knowledge

        if not lazy_knowledge:
            get_knowledge()

        def search(ctx, args):
            return {
                "matches": get_knowledge().query(
                    ctx.principal,
                    args["query"],
                    ctx.knowledge_base_id,
                    args.get("topK", 5),
                )
            }

        def query(ctx, args):
            matches = get_knowledge().query(ctx.principal, args["query"], ctx.knowledge_base_id, args.get("topK", 5))
            sources = [{**item, "position": position} for position, item in enumerate(matches, start=1)]
            return {
                "matches": matches,
                "sources": sources,
                "answer": model.answer(
                    args["query"] + "\n请按 sources.position 用 [编号] 标注依据；仅引用提供的来源。",
                    {"sources": sources},
                    [],
                )
                if sources
                else "",
            }

        for name, description, handler in (
            ("knowledge.search", "按用户和知识库检索，返回前Java再次授权", search),
            (
                "knowledge.query",
                "基于有权访问的文档片段回答，返回编号来源、文档ID、版本和片段；无来源不生成回答",
                query,
            ),
        ):
            registry.register(
                ToolDefinition(
                    name=name,
                    description=description,
                    required_scopes=["knowledge:read"],
                    input_schema=schema(
                        {
                            "query": string,
                            "topK": {"type": "integer", "minimum": 1, "maximum": 20},
                        },
                        ("query",),
                    ),
                ),
                handler,
            )
    return registry, knowledge
