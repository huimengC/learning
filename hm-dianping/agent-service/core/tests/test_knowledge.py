"""Reference: Dify QdrantVector + qdrant-client local fusion/metadata tests."""

import pytest
from qdrant_client import QdrantClient, models

from learning_agent.knowledge import KnowledgeService
from learning_agent.schemas import Principal


class Embeddings:
    def __init__(self):
        self.calls = 0

    def dense(self, texts):
        self.calls += 1
        return [[1.0, 0.0, 0.5] for _ in texts]

    def sparse(self, texts):
        return [models.SparseVector(indices=[1], values=[1.0]) for _ in texts]


def make():
    documents = {
        "d1": {"id": "d1", "content": "# heading\nOwned material.", "version": 1},
        "d2": {"id": "d2", "content": "# secret\nOther private material.", "version": 1},
    }
    allowed = {("7", "d1"), ("8", "d2")}

    def read(p, doc):
        if (p.user_id, doc) not in allowed:
            raise PermissionError("Java resource denied")
        return documents[doc]

    embed = Embeddings()
    import fakeredis

    redis = fakeredis.FakeRedis()
    service = KnowledgeService(
        QdrantClient(":memory:"),
        embed,
        read,
        lambda q, items, k: items[:k],
        dimension=3,
        read_metadata=lambda p, d: {"status": "active", "version": documents[d]["version"]},
        mutation_lock=lambda u, k, d: redis.lock(u + ":" + k + ":" + d, timeout=30, blocking_timeout=5),
    )
    return service, embed, allowed


def principal(user):
    return Principal(user_id=user, scopes={"knowledge:read", "knowledge:write"}, bearer="not-in-index")


def test_hybrid_search_filters_user_and_knowledge_base_then_rechecks_java():
    service, embed, allowed = make()
    service.index(principal("7"), "d1", "kb1", "CHAPTER")
    service.index(principal("8"), "d2", "kb1", "FIXED")
    results = service.query(principal("7"), "material", "kb1", 5)
    assert results and all(r["documentId"] == "d1" for r in results)
    assert service.query(principal("7"), "material", "kb2", 5) == []
    allowed.remove(("7", "d1"))
    assert service.query(principal("7"), "material", "kb1", 5) == []
    assert "not-in-index" not in str(service.client.scroll(service.collection, limit=100))


def test_content_hash_reuses_index_and_dimension_is_enforced():
    service, embed, _ = make()
    one = service.index(principal("7"), "d1", "kb1", "FIXED")
    calls = embed.calls
    two = service.index(principal("7"), "d1", "kb1", "FIXED")
    assert one["contentHash"] == two["contentHash"] and two["reused"] is True
    assert embed.calls == calls
    service.dimension = 4
    with pytest.raises(ValueError):
        service.query(principal("7"), "query", "kb1", 5)


def test_index_only_reads_authoritative_document_and_checks_scope():
    service, _, _ = make()
    with pytest.raises(PermissionError):
        service.index(principal("7"), "d2", "kb1", "FIXED")
    no_scope = principal("7").model_copy(update={"scopes": set()})
    with pytest.raises(PermissionError):
        service.query(no_scope, "x", "kb1", 5)


def test_deleted_document_event_removes_only_owned_index_without_fetching_deleted_bytes():
    service, _, _ = make()
    service.index(principal("7"), "d1", "kb1", "FIXED")
    service.index(principal("8"), "d2", "kb1", "FIXED")
    checked = []

    def metadata(p, doc):
        checked.append((p.user_id, doc))
        return {"status": "deleted"}

    service.read_metadata = metadata
    service.read_document = lambda *args: pytest.fail("Deleted MinIO content must not be read")
    assert service.sync(principal("7"), "d1", "kb1")["deleted"] is True
    assert checked == [("7", "d1")]
    assert service.client.count(service.collection, count_filter=service._filter("7", "kb1"), exact=True).count == 0
    assert service.client.count(service.collection, count_filter=service._filter("8", "kb1"), exact=True).count > 0


def test_delayed_event_synchronizes_current_authoritative_version_and_reuses_it():
    service, embed, _ = make()
    service.read_metadata = lambda p, d: {"status": "active", "version": 1}
    one = service.sync(principal("7"), "d1", "kb1", "FIXED")
    calls = embed.calls
    two = service.sync(principal("7"), "d1", "kb1", "FIXED")
    assert two["reused"] is True and two["contentHash"] == one["contentHash"]
    assert embed.calls == calls


def test_slow_deleted_event_cannot_erase_the_restored_version_from_another_worker():
    from concurrent.futures import ThreadPoolExecutor
    from threading import Event

    import fakeredis

    service, _, _ = make()
    redis = fakeredis.FakeRedis()
    service.mutation_lock = lambda user, kb, doc: redis.lock(
        "index:" + user + ":" + kb + ":" + doc, timeout=30, blocking_timeout=5
    )
    captured = Event()
    restore_started = Event()
    body_read = Event()
    release = Event()
    original_read = service.read_document

    def metadata(p, doc):
        if release.is_set():
            return {"status": "active", "version": 3}
        captured.set()
        assert release.wait(5)
        return {"status": "deleted"}

    def restored_read(p, doc):
        body_read.set()
        return {**original_read(p, doc), "version": 3, "status": "active"}

    service.read_metadata = metadata
    service.read_document = restored_read

    def restore():
        restore_started.set()
        return service.index(principal("7"), "d1", "kb1", "FIXED")

    with ThreadPoolExecutor(max_workers=2) as pool:
        deletion = pool.submit(service.sync, principal("7"), "d1", "kb1", "FIXED")
        assert captured.wait(5)
        restored = pool.submit(restore)
        assert restore_started.wait(5)
        try:
            assert not body_read.wait(0.15), "Concurrent restore bypassed the mutation owner lock"
        finally:
            release.set()
        assert deletion.result()["deleted"] is True
        assert restored.result()["version"] == 3
    assert service.client.count(service.collection, exact=True).count > 0


def test_content_changed_during_embedding_is_not_published_as_a_current_index():
    service, _, _ = make()
    service.read_metadata = lambda p, d: {"status": "active", "version": 2}
    with pytest.raises(ValueError, match="changed during indexing"):
        service.index(principal("7"), "d1", "kb1", "FIXED")
    assert service.client.count(service.collection, exact=True).count == 0
