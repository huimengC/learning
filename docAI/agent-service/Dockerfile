# Reference: Dify api/Dockerfile, FastAPI Python container deployment.
FROM python:3.13-slim
ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
WORKDIR /app
COPY agent-service/requirements-tested.txt /opt/agent/requirements-tested.txt
RUN pip install --no-cache-dir -r /opt/agent/requirements-tested.txt && useradd --create-home agent
COPY agent-service/requirements-telemetry.txt /opt/agent/requirements-telemetry.txt
RUN pip install --no-cache-dir -r /opt/agent/requirements-telemetry.txt
COPY agent-service /app
RUN pip install --no-cache-dir --no-deps /app/wheels/learning_agent_core-1.1.0-py3-none-any.whl /app
USER agent
EXPOSE 8090
CMD ["uvicorn", "app.main:create_app", "--factory", "--host", "0.0.0.0", "--port", "8090"]
