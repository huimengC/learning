"""RedisLockRegistry compare/delete pattern applied to a bound approval value."""

import fakeredis
import pytest

from learning_agent.store import RunStore


def test_wrong_identity_cannot_burn_another_users_approval():
    store = RunStore(fakeredis.FakeRedis(decode_responses=True), "approval-binding")
    approval = store.approval("run-7", "7", "parameters", {})
    with pytest.raises(ValueError):
        store.consume_approval(approval["token"], "run-8", "8", "parameters")
    store.consume_approval(approval["token"], "run-7", "7", "parameters")
    with pytest.raises(ValueError):
        store.consume_approval(approval["token"], "run-7", "7", "parameters")
