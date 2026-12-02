"""Adapted: RabbitMQ tutorials python/worker.py/new_task.py, redis-py Streams APIs."""

import json
import logging
import time
import uuid

import pika
from redis.exceptions import ResponseError

logger = logging.getLogger(__name__)


class DispatchOutbox:
    """transaction-outbox processNowInternal: persist, lock, confirm, retry later."""

    def __init__(self, store, queue):
        self.store, self.queue = store, queue

    def enqueue(self, run_id, encrypted_bearer):
        """同一 Redis 事务保存加密凭据与投递意图，然后尝试发布。"""
        identity = uuid.uuid4().hex
        pipe = self.store.redis.pipeline()
        pipe.set(self.store.key("credential", run_id), encrypted_bearer, ex=self.store.ttl)
        pipe.hset(self.store.key("dispatch-entry", identity), mapping={"runId": run_id, "attempts": 0})
        pipe.zadd(self.store.key("dispatch", "pending"), {identity: time.time()})
        pipe.execute()
        self.flush(identity=identity)

    def flush(self, now=None, identity=None, stopped=None):
        """逐条锁定到期意图；broker 确认后删除，发布失败保留记录供下次重投。"""
        now = time.time() if now is None else now
        pending = self.store.key("dispatch", "pending")
        entries = [identity] if identity else self.store.redis.zrangebyscore(pending, 0, now, start=0, num=100)
        for identity in entries:
            if stopped is not None and stopped.is_set():
                break
            lock = self.store.redis.lock(self.store.key("dispatch-lock", identity), timeout=30, blocking=False)
            if not lock.acquire(blocking=False):
                continue
            key = self.store.key("dispatch-entry", identity)
            try:
                entry = self.store.redis.hgetall(key)
                if not entry:
                    self.store.redis.zrem(pending, identity)
                    continue
                value = self.store.redis.get(self.store.key("run", entry["runId"]))
                if value is not None and json.loads(value)["status"] == "queued":
                    self.queue.publish(entry["runId"])
                pipe = self.store.redis.pipeline()
                pipe.delete(key)
                pipe.zrem(pending, identity)
                pipe.execute()
            except (OSError, pika.exceptions.AMQPError) as exc:
                # Broker outage leaves a visible durable attempt; no fake delivery acknowledgement.
                pipe = self.store.redis.pipeline()
                pipe.hincrby(key, "attempts", 1)
                pipe.hset(key, mapping={"error": type(exc).__name__, "lastAttemptAt": time.time()})
                pipe.zadd(pending, {identity: time.time() + 5})
                pipe.execute()
                logger.warning(
                    "Agent dispatch failed; run=%s attempt retained (%s)", entry["runId"], type(exc).__name__
                )
            finally:
                lock.release()


class RabbitQueue:
    def __init__(self, url, name, task_timeout=180):
        self.url, self.name, self.task_timeout = url, name, task_timeout

    def _connection(self):
        params = pika.URLParameters(self.url)
        params.heartbeat = max(600, 2 * (self.task_timeout + 90))
        params.blocked_connection_timeout = 5
        params.socket_timeout = 5
        params.stack_timeout = 10
        params.connection_attempts = 1
        connection = pika.BlockingConnection(params)
        channel = connection.channel()
        channel.queue_declare(queue=self.name, durable=True, arguments={"x-queue-type": "quorum"})
        return connection, channel

    def publish(self, run_id):
        connection, channel = self._connection()
        try:
            channel.confirm_delivery()
            channel.basic_publish(
                exchange="",
                routing_key=self.name,
                body=run_id.encode(),
                mandatory=True,
                properties=pika.BasicProperties(delivery_mode=2, content_type="text/plain"),
            )
        finally:
            connection.close()

    def consume(self, handler):
        """业务处理返回后才 ACK；连接中断由部署层重启进程，不伪造成功。"""
        connection, channel = self._connection()

        def callback(ch, method, properties, body):
            # Handler persists terminal/paused state before acknowledging delivery.
            handler(body.decode())
            ch.basic_ack(delivery_tag=method.delivery_tag)

        channel.basic_qos(prefetch_count=1)
        channel.basic_consume(queue=self.name, on_message_callback=callback)
        try:
            channel.start_consuming()
        finally:
            connection.close()


class RedisQueue:
    def __init__(self, redis, name):
        self.redis, self.name = redis, name
        self.consumer = uuid.uuid4().hex
        try:
            redis.xgroup_create(name, "agent-workers", id="0", mkstream=True)
        except ResponseError as exc:
            if "BUSYGROUP" not in str(exc):
                raise

    def publish(self, run_id):
        self.redis.xadd(self.name, {"runId": run_id})

    def consume(self, handler):
        """优先接管闲置 pending，再处理新消息；完成业务后确认消费。"""
        while True:
            claimed = self.redis.xautoclaim(
                self.name, "agent-workers", self.consumer, min_idle_time=600000, start_id="0-0", count=1
            )
            records = claimed[1]
            if not records:
                batch = self.redis.xreadgroup("agent-workers", self.consumer, {self.name: ">"}, count=1, block=1000)
                records = batch[0][1] if batch else []
            for identity, data in records:
                handler(data["runId"])
                self.redis.xack(self.name, "agent-workers", identity)
