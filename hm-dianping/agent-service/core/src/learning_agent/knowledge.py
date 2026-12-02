"""Adapted: Dify QdrantVector/splitters; Qdrant local fusion tests; SemanticChunker."""

import hashlib
import re
import uuid

import numpy as np
from langchain_text_splitters import MarkdownHeaderTextSplitter, RecursiveCharacterTextSplitter
from qdrant_client import models


class Embeddings:
    def __init__(self, client, api_key, model, dimension, sparse_model="Qdrant/bm25"):
        self.client, self.api_key, self.model, self.dimension = client, api_key, model, dimension
        from fastembed import SparseTextEmbedding

        self.sparse_model = SparseTextEmbedding(model_name=sparse_model)

    def dense(self, texts):
        response = self.client.post(
            "/embeddings",
            headers={"Authorization": "Bearer " + self.api_key},
            json={"model": self.model, "input": texts, "dimensions": self.dimension},
            timeout=60,
        )
        response.raise_for_status()
        return [item["embedding"] for item in sorted(response.json()["data"], key=lambda x: x["index"])]

    def sparse(self, texts):
        return [
            models.SparseVector(indices=item.indices.tolist(), values=item.values.tolist())
            for item in self.sparse_model.embed(texts)
        ]


class Reranker:
    def __init__(self, client, api_key, model):
        self.client, self.api_key, self.model = client, api_key, model

    def __call__(self, query, items, limit):
        if not items:
            return []
        response = self.client.post(
            "/rerank",
            headers={"Authorization": "Bearer " + self.api_key},
            json={
                "model": self.model,
                "query": query,
                "documents": [x["content"] for x in items],
                "top_n": limit,
                "return_documents": False,
            },
            timeout=30,
        )
        response.raise_for_status()
        return [{**items[result["index"]], "score": result["relevance_score"]} for result in response.json()["results"]]


def split_text(text, strategy, embeddings, size=800, overlap=100):
    """按指定固定/章节/语义策略分段，overlap 保留相邻段的上下文。"""
    splitter = RecursiveCharacterTextSplitter(
        chunk_size=size, chunk_overlap=overlap, separators=["\n\n", "\n", "。", ". ", " ", ""]
    )
    strategy = strategy.upper()
    if strategy == "FIXED":
        return splitter.split_text(text)
    if strategy == "CHAPTER":
        chapters = MarkdownHeaderTextSplitter(
            headers_to_split_on=[("#", "h1"), ("##", "h2"), ("###", "h3")], strip_headers=False
        ).split_text(text)
        return [chunk for chapter in chapters for chunk in splitter.split_text(chapter.page_content)]
    if strategy in {"SEMANTIC", "HYBRID", "AUTO"}:
        sentences = [s for s in re.split(r"(?<=[.!?。！？])\s*", text) if s]
        if len(sentences) <= 1:
            return splitter.split_text(text)
        combined = [" ".join(sentences[max(0, i - 1) : i + 2]) for i in range(len(sentences))]
        vectors = np.asarray(embeddings.dense(combined), dtype=float)
        lengths = np.linalg.norm(vectors, axis=1)
        if np.any(lengths == 0):
            raise ValueError("Semantic embeddings must not be zero vectors")
        distances = 1 - np.sum(vectors[:-1] * vectors[1:], axis=1) / (lengths[:-1] * lengths[1:])
        threshold = np.percentile(distances, 95)
        ends = [i + 1 for i, value in enumerate(distances) if value > threshold] + [len(sentences)]
        chunks = []
        start = 0
        for end in ends:
            chunks.extend(splitter.split_text(" ".join(sentences[start:end])))
            start = end
        return chunks
    raise ValueError("Unknown chunk strategy: " + strategy)


class KnowledgeService:
    def __init__(
        self,
        client,
        embeddings,
        read_document,
        rerank,
        dimension=1024,
        collection="docai_knowledge_v1",
        *,
        read_metadata,
        mutation_lock,
    ):
        self.client, self.embeddings, self.read_document, self.rerank = client, embeddings, read_document, rerank
        self.dimension, self.collection = dimension, collection
        self.read_metadata = read_metadata
        self.mutation_lock = mutation_lock
        if not client.collection_exists(collection):
            client.create_collection(
                collection,
                vectors_config={"dense": models.VectorParams(size=dimension, distance=models.Distance.COSINE)},
                sparse_vectors_config={"sparse": models.SparseVectorParams(modifier=models.Modifier.IDF)},
            )
        for field in ("userId", "knowledgeBaseId", "documentId", "contentHash"):
            client.create_payload_index(collection, field, models.PayloadSchemaType.KEYWORD)

    def _filter(self, user, kb, document=None, content_hash=None):
        """同时限制用户与知识库；文档和内容哈希用于定位指定版本的向量。"""
        fields = {"userId": user, "knowledgeBaseId": kb}
        if document is not None:
            fields["documentId"] = document
        if content_hash is not None:
            fields["contentHash"] = content_hash
        return models.Filter(
            must=[models.FieldCondition(key=k, match=models.MatchValue(value=v)) for k, v in fields.items()]
        )

    def _dense(self, texts):
        vectors = self.embeddings.dense(texts)
        if len(vectors) != len(texts) or any(len(v) != self.dimension for v in vectors):
            raise ValueError("Embedding dimensions/count do not match configured collection")
        return vectors

    def index(self, principal, document_id, kb, strategy="HYBRID"):
        """持有文档变更锁后建立索引，避免重建与删除相互覆盖。"""
        with self.mutation_lock(principal.user_id, kb, document_id):
            return self._index(principal, document_id, kb, strategy)

    def _index(self, principal, document_id, kb, strategy):
        """从 Java 读取授权正文，以版本和内容哈希去重，再写入稠密/稀疏向量。"""
        if "knowledge:write" not in principal.scopes:
            raise PermissionError("knowledge:write scope required")
        document = self.read_document(principal, document_id)
        if document.get("status") == "deleted":
            raise ValueError("Deleted document cannot be indexed")
        content = document["content"]
        version = document["version"]
        digest = hashlib.sha256((str(version) + ":" + strategy + ":" + content).encode()).hexdigest()
        match = self._filter(principal.user_id, kb, document_id, digest)
        if self.client.count(self.collection, count_filter=match, exact=True).count:
            return {"documentId": document_id, "contentHash": digest, "reused": True}
        chunks = split_text(content, strategy, self.embeddings)
        if not chunks:
            raise ValueError("Document contains no indexable content")
        dense = self._dense(chunks)
        sparse = self.embeddings.sparse(chunks)
        points = []
        for i, chunk in enumerate(chunks):
            identity = str(uuid.uuid5(uuid.NAMESPACE_URL, f"{principal.user_id}/{kb}/{document_id}/{digest}/{i}"))
            points.append(
                models.PointStruct(
                    id=identity,
                    vector={"dense": dense[i], "sparse": sparse[i]},
                    payload={
                        "userId": principal.user_id,
                        "knowledgeBaseId": kb,
                        "documentId": document_id,
                        "version": version,
                        "contentHash": digest,
                        "chunk": i,
                        "content": chunk,
                    },
                )
            )
        self.client.upsert(self.collection, points=points, wait=True)
        # Dify DocumentIndexingService discards only this run's writes if the source changed.
        current = self.read_metadata(principal, document_id)
        if current["status"] == "deleted" or current["version"] != version:
            self.client.delete(
                self.collection, points_selector=models.PointIdsList(points=[p.id for p in points]), wait=True
            )
            raise ValueError("Document changed during indexing; retry against the current version")
        old = self._filter(principal.user_id, kb, document_id)
        old.must_not = [models.FieldCondition(key="contentHash", match=models.MatchValue(value=digest))]
        self.client.delete(self.collection, points_selector=models.FilterSelector(filter=old), wait=True)
        return {
            "documentId": document_id,
            "version": version,
            "chunks": len(chunks),
            "contentHash": digest,
            "reused": False,
        }

    def sync(self, principal, document_id, kb, strategy="HYBRID"):
        """根据文档变更事件同步索引；删除事件清理向量，更新事件读取最新正文。"""
        with self.mutation_lock(principal.user_id, kb, document_id):
            metadata = self.read_metadata(principal, document_id)
            if metadata["status"] == "deleted":
                if "knowledge:write" not in principal.scopes:
                    raise PermissionError("knowledge:write scope required")
                self.client.delete(
                    self.collection,
                    points_selector=models.FilterSelector(filter=self._filter(principal.user_id, kb, document_id)),
                    wait=True,
                )
                return {"documentId": document_id, "deleted": True}
            return self._index(principal, document_id, kb, strategy)

    def query(self, principal, query, kb, limit=5):
        """融合稠密/稀疏候选并重排；返回前复核 Java 权限及当前版本，来源可追溯。"""
        if "knowledge:read" not in principal.scopes:
            raise PermissionError("knowledge:read scope required")
        if not 1 <= limit <= 20:
            raise ValueError("topK must be between 1 and 20")
        dense = self._dense([query])[0]
        sparse = self.embeddings.sparse([query])[0]
        filters = self._filter(principal.user_id, kb)
        hits = self.client.query_points(
            self.collection,
            prefetch=[
                models.Prefetch(query=dense, using="dense", filter=filters, limit=limit * 4),
                models.Prefetch(query=sparse, using="sparse", filter=filters, limit=limit * 4),
            ],
            query=models.FusionQuery(fusion=models.Fusion.RRF),
            query_filter=filters,
            limit=limit * 4,
            with_payload=True,
        ).points
        allowed = []
        documents = {}
        for hit in hits:
            item = hit.payload
            doc_id = item["documentId"]
            try:
                if doc_id not in documents:
                    documents[doc_id] = self.read_document(principal, doc_id)
            except PermissionError:
                continue
            if documents[doc_id]["version"] != item["version"]:
                continue
            allowed.append({**item, "score": hit.score})
        return self.rerank(query, allowed, limit)

    def segments(self, principal, document_id, kb):
        self.read_document(principal, document_id)
        points, _ = self.client.scroll(
            self.collection,
            scroll_filter=self._filter(principal.user_id, kb, document_id),
            limit=1000,
            with_payload=True,
        )
        return [p.payload for p in sorted(points, key=lambda p: p.payload["chunk"])]

    def delete(self, principal, document_id, kb):
        """锁定指定用户/知识库/文档的索引删除，不影响其他用户的数据。"""
        if "knowledge:write" not in principal.scopes:
            raise PermissionError("knowledge:write scope required")
        with self.mutation_lock(principal.user_id, kb, document_id):
            self.read_metadata(principal, document_id)
            self.client.delete(
                self.collection,
                points_selector=models.FilterSelector(filter=self._filter(principal.user_id, kb, document_id)),
                wait=True,
            )
        return {"documentId": document_id, "deleted": True}
