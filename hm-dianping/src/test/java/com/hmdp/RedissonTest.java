package com.hmdp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.redisson.Redisson;
import org.redisson.config.Config;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

/** redisson/redisson RedissonLockTest#testReentrancy; only the isolated cache Redis. */
@EnabledIfSystemProperty(named="cache.integration",matches="true")
class RedissonTest {
    @Test void lockIsReentrantButNotAcquirableByAnotherThread() throws Exception {
        Config config=new Config();config.useSingleServer().setAddress("redis://127.0.0.1:16680");
        var client=Redisson.create(config);
        var lock=client.getLock("offline-lock-"+UUID.randomUUID());
        try {
            assertTrue(lock.tryLock());assertTrue(lock.tryLock());lock.unlock();
            AtomicBoolean acquired=new AtomicBoolean();
            Thread other=new Thread(()->acquired.set(client.getLock(lock.getName()).tryLock()));
            other.start();other.join();assertFalse(acquired.get());
            lock.unlock();assertFalse(lock.isLocked());
        } finally { client.shutdown(); }
    }
}
