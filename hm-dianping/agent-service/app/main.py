"""Reference: FastAPI application factory; RedisSaver context-manager lifecycle."""

from learning_agent.bootstrap import application, worker
from learning_agent.settings import Settings

from app.tools.catalog import create_catalog


def create_app():
    return application(Settings(), create_catalog)


if __name__ == "__main__":
    worker(Settings(), create_catalog)
