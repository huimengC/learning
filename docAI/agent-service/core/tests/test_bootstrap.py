"""FastAPI official lifespan example, with actual application factory and TestClient."""

from contextlib import contextmanager
from types import SimpleNamespace

from fastapi.testclient import TestClient

from learning_agent import bootstrap


def test_factory_resources_are_closed_at_asgi_shutdown(monkeypatch):
    events = []

    @contextmanager
    def components(settings, catalog):
        events.append("opened")
        try:
            yield SimpleNamespace(), object(), object(), object(), None
        finally:
            events.append("closed")

    monkeypatch.setattr(bootstrap, "components", components)
    app = bootstrap.application(SimpleNamespace(service_name="offline"), None)
    with TestClient(app) as client:
        assert client.get("/health").json()["status"] == "up"
        assert events == ["opened"]
    assert events == ["opened", "closed"]
