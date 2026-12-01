"""Reference: FastAPI application factory; RedisSaver context-manager lifecycle."""

from functools import partial

from learning_agent.auth import Authenticator
from learning_agent.bootstrap import application, worker
from learning_agent.settings import Settings

from app.interview import install_interview_routes
from app.tools.catalog import create_catalog


def load_settings():
    settings = Settings()
    settings.file_base_url = settings.document_base_url
    return settings


def create_app():
    settings = load_settings()
    extensions = {}
    app = application(settings, partial(create_catalog, extensions=extensions))
    auth = Authenticator(settings.jwt_public_key.read_bytes(), settings.jwt_issuer, settings.jwt_audience)
    install_interview_routes(app, extensions["interview"], auth)
    app.version = "1.1.0"
    return app


if __name__ == "__main__":
    worker(load_settings(), create_catalog)
