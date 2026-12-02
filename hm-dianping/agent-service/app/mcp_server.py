"""Private MCP stdio entry point, adapted from the official SDK simple-tool server."""

from learning_agent.mcp_transport import serve
from learning_agent.settings import Settings

from app.tools.catalog import create_catalog

if __name__ == "__main__":
    serve(Settings(), create_catalog)
