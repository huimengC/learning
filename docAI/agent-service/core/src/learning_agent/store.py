"""Adapted: redis-py test_pipeline WATCH/MULTI; Dify task/tenant-key isolation."""

import json
import time
import uuid

TERMINAL = {"success", "failed", "cancelled"}


class RunStore:
    def __init__(self, redis, namespace: str, ttl: int = 604800):
        """ns 隔离两个业务系统；ttl 为任务、凭据和事件的保留时间（秒）。"""
        self.redis, self.ns, self.ttl = redis, namespace, ttl

    def key(self, kind, identity):
        return f"{self.ns}:v1:{kind}:{identity}"

    def create(self, user_id, request, identity=None, credential=None):
        """用 WATCH/MULTI 创建任务并关联用户；重复业务事件不会重建原任务。"""
        run_id = identity or "agent-" + uuid.uuid4().hex
        run = {
            "runId": run_id,
            "traceId": run_id,
            "userId": user_id,
            "status": "queued",
            "request": request,
            "createdAt": time.time(),
            "result": {},
            "answer": "",
        }
        key = self.key("run", run_id)
        result = {}
        created = {"value": False}

        def transaction(pipe):
            value = pipe.get(key)
            created["value"] = value is None
            result.clear()
            result.update(json.loads(value) if value is not None else run)
            if result["userId"] != user_id:
                raise PermissionError("Run belongs to another user")
            if value is not None:
                return
            pipe.multi()
            pipe.set(key, json.dumps(run), ex=self.ttl)
            pipe.zadd(self.key("user", user_id), {run_id: time.time()})
            pipe.expire(self.key("user", user_id), self.ttl)
            if credential is not None:
                pipe.set(self.key("credential", run_id), credential, ex=self.ttl)

        self.redis.transaction(transaction, key)
        if created["value"]:
            self.event(run_id, "queued", {})
        return result

    def get(self, run_id):
        value = self.redis.get(self.key("run", run_id))
        if value is None:
            raise KeyError("Run does not exist")
        return json.loads(value)

    def require(self, run_id, user_id):
        """读取任务并核对所有者，所有面向用户的任务操作经过此边界。"""
        run = self.get(run_id)
        if run["userId"] != user_id:
            raise PermissionError("Run belongs to another user")
        return run

    def update(self, run_id, **changes):
        """原子更新状态；取消后只允许补记已完成结果，不能重新置为成功。"""
        key = self.key("run", run_id)
        result = {}

        def transaction(pipe):
            data = pipe.get(key)
            if data is None:
                raise KeyError("Run does not exist")
            run = json.loads(data)
            if run["status"] != "cancelled":
                run.update(changes)
            else:
                # Cancellation stops subsequent steps; it cannot undo an in-flight business effect.
                run.update({key: value for key, value in changes.items() if key in {"result", "plan"}})
            result.update(run)
            pipe.multi()
            pipe.set(key, json.dumps(run), ex=self.ttl)

        self.redis.transaction(transaction, key)
        return result

    def list(self, user_id):
        runs = []
        for run_id in self.redis.zrevrange(self.key("user", user_id), 0, 49):
            value = self.redis.get(self.key("run", run_id))
            if value is not None:
                runs.append(json.loads(value))
        return runs

    def event(self, run_id, kind, data):
        key = self.key("events", run_id)
        self.redis.xadd(key, {"kind": kind, "data": json.dumps(data)}, maxlen=2000)
        self.redis.expire(key, self.ttl)

    def approval(self, run_id, user_id, fingerprint, detail):
        """生成十分钟有效的审批凭据，绑定工具参数摘要而非泛化写权限。"""
        token = uuid.uuid4().hex
        self.redis.set(
            self.key("approval", token),
            json.dumps({"runId": run_id, "userId": user_id, "fingerprint": fingerprint}),
            ex=600,
        )
        return {"token": token, "expiresIn": 600, **detail}

    def consume_approval(self, token, run_id, user_id, fingerprint):
        # RedisLockRegistry/unlock.lua: compare ownership and consume in the same Redis operation.
        """以 Lua 原子比较并消费绑定信息，防止重放或跨用户使用审批。"""
        expected = {"runId": run_id, "userId": user_id, "fingerprint": fingerprint}
        consumed = self.redis.eval(
            """
            if redis.call('get', KEYS[1]) == ARGV[1] then
                return redis.call('del', KEYS[1])
            end
            return 0
            """,
            1,
            self.key("approval", token),
            json.dumps(expected),
        )
        if consumed != 1:
            raise ValueError("Approval expired, replayed, or bound to different arguments")

    def create_conversation(self, user_id):
        identity = uuid.uuid4().hex
        self.redis.set(self.key("conversation", identity), json.dumps({"userId": user_id, "messages": []}), ex=self.ttl)
        self.redis.zadd(self.key("conversations", user_id), {identity: time.time()})
        self.redis.expire(self.key("conversations", user_id), self.ttl)
        return identity

    def conversations(self, user_id):
        return [
            {"conversationId": cid, **self.conversation(cid, user_id)}
            for cid in self.redis.zrevrange(self.key("conversations", user_id), 0, 49)
            if self.redis.exists(self.key("conversation", cid))
        ]

    def conversation(self, identity, user_id):
        value = self.redis.get(self.key("conversation", identity))
        if value is None:
            raise KeyError("Conversation does not exist")
        data = json.loads(value)
        if data["userId"] != user_id:
            raise PermissionError("Conversation belongs to another user")
        return data

    def append_conversation(self, identity, user_id, user, assistant):
        key = self.key("conversation", identity)

        def transaction(pipe):
            value = pipe.get(key)
            if value is None:
                raise KeyError("Conversation does not exist")
            data = json.loads(value)
            if data["userId"] != user_id:
                raise PermissionError("Conversation belongs to another user")
            data["messages"] = (
                data["messages"] + [{"role": "user", "content": user}, {"role": "assistant", "content": assistant}]
            )[-40:]
            pipe.multi()
            pipe.set(key, json.dumps(data), ex=self.ttl)

        self.redis.transaction(transaction, key)
