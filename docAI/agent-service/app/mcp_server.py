"""Private MCP stdio entry point, adapted from the official SDK simple-tool server."""

from functools import partial

from learning_agent.mcp_transport import serve

from app.main import load_settings
from app.tools.catalog import create_catalog

if __name__ == "__main__":
    serve(load_settings(), partial(create_catalog, lazy_knowledge=True))
