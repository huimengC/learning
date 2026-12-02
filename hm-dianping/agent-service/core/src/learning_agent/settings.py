"""Adapted: Dify Pydantic Settings configuration and external secrets."""

from pathlib import Path

from pydantic import Field, SecretStr
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore", case_sensitive=False)
    service_name: str
    enable_otel: bool = False
    jwt_public_key: Path
    jwt_issuer: str
    jwt_audience: str
    redis_url: str = "redis://agent-redis:6379/0"
    model_base_url: str = "https://dashscope.aliyuncs.com/compatible-mode/v1"
    model_name: str = "qwen-plus"
    model_api_key: SecretStr
    java_service_token: SecretStr
    token_vault_key: SecretStr
    java_base_url: str
    document_base_url: str = "http://document:8084"
    file_base_url: str = "http://file:8082"
    queue_backend: str = "redis"
    rabbitmq_url: str = "amqp://guest:guest@rabbitmq:5672/%2F"
    queue_name: str = "agent.runs.v1"
    qdrant_url: str = "http://qdrant:6333"
    qdrant_api_key: SecretStr = SecretStr("")
    embedding_model: str = "text-embedding-v4"
    embedding_dimension: int = 1024
    sparse_model: str = "Qdrant/bm25"
    rerank_base_url: str = "https://api.jina.ai/v1"
    rerank_model: str = "jina-reranker-v2-base-multilingual"
    rerank_api_key: SecretStr = SecretStr("")
    enable_knowledge: bool = False
    task_timeout: int = Field(default=180, ge=10, le=600)
