package com.hmdp.order;

import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONUtil;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

import lombok.extern.slf4j.Slf4j;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.*;

/** References: yudao Stream listener/Pending resend; RuoYi bounded executor lifecycle. */
@Slf4j
@Component
public class SeckillOrderWorker {
    public static final String STREAM = "hmdp:seckill:v2:orders";
    public static final String GROUP = "hmdp-orders-v2";
    private final StringRedisTemplate redis;
    private final SeckillOrderPersistence persistence;
    private final ScheduledExecutorService executor;
    private final int concurrency;
    // 每个进程唯一的消费者身份，用于接管崩溃进程遗留的 pending 消息。
    private final String consumer = UUID.randomUUID().toString();

    @Value("${hmdp.seckill.migrate-legacy:false}")
    private boolean migrateLegacy;

    @Value("${hmdp.seckill.consumer-enabled:true}")
    private boolean enabled = true;

    @Value("${hmdp.seckill.pending-idle-ms:30000}")
    private long idleMillis = 30000;

    @Value("${hmdp.seckill.max-attempts:5}")
    private int maxAttempts = 5;

    public SeckillOrderWorker(StringRedisTemplate redis, SeckillOrderPersistence persistence) {
        this(redis, persistence, 1);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public SeckillOrderWorker(
            StringRedisTemplate redis,
            SeckillOrderPersistence persistence,
            @Value("${hmdp.seckill.concurrency:2}") int concurrency) {
        if (concurrency < 1 || concurrency > 32)
            throw new IllegalArgumentException("seckill concurrency must be 1..32");
        this.redis = redis;
        this.persistence = persistence;
        this.concurrency = concurrency;
        this.executor = Executors.newScheduledThreadPool(concurrency);
    }

    public static <T> DefaultRedisScript<T> script(String file, Class<T> type) {
        DefaultRedisScript<T> script = new DefaultRedisScript<>();
        script.setLocation(new ClassPathResource(file));
        script.setResultType(type);
        return script;
    }

    public static String reservation(long id) {
        return "hmdp:seckill:v2:reservation:" + id;
    }

    public static String buyers(long id) {
        return "hmdp:seckill:v2:buyers:" + id;
    }

    @PostConstruct
    public void start() {
        if (!enabled) return;
        persistence.verifySchema();
        if (migrateLegacy) {
            while (redis.execute(
                            script("migrate-legacy-v2.lua", Long.class),
                            Arrays.asList("stream.orders", STREAM),
                            consumer)
                    > 0) {
                log.info("Migrated legacy seckill reservation batch");
            }
        }
        redis.execute(script("group-v2.lua", Long.class), Collections.singletonList(STREAM), GROUP);
        for (int i = 0; i < concurrency; i++)
            executor.scheduleWithFixedDelay(
                    () -> {
                        try {
                            poll();
                        } catch (Exception e) {
                            log.error("Seckill consumer polling failed; pending retained", e);
                        }
                    },
                    0,
                    200,
                    TimeUnit.MILLISECONDS);
    }

    /** Lua 先接管闲置 pending 再读取新消息；落单确认与补偿由后续处理决定。 */
    public void poll() {
        String json =
                redis.execute(
                        script("poll-v2.lua", String.class),
                        Collections.singletonList(STREAM),
                        GROUP,
                        consumer,
                        String.valueOf(idleMillis));
        JSONArray records = JSONUtil.parseArray(json);
        for (Object item : records) {
            JSONArray record = JSONUtil.parseArray(item);
            String messageId = record.getStr(0);
            JSONArray fields = record.getJSONArray(1);
            Map<String, String> data = new HashMap<>();
            for (int i = 0; i < fields.size(); i += 2)
                data.put(fields.getStr(i), fields.getStr(i + 1));
            process(
                    messageId,
                    Long.parseLong(data.get("id")),
                    Long.parseLong(data.get("userId")),
                    Long.parseLong(data.get("voucherId")));
        }
    }

    public void process(String messageId, long orderId, long userId, long voucherId) {
        try {
            persistence.create(orderId, userId, voucherId);
        } catch (Exception e) {
            Long attempts = redis.opsForHash().increment(reservation(orderId), "attempts", 1);
            log.error("Seckill persistence failed orderId={} attempt={}", orderId, attempts, e);
            if (attempts < maxAttempts) return;
            // On database unavailability this query must throw; never compensate an uncertain
            // commit.
            if (persistence.markFailed(orderId, userId, voucherId, e.getClass().getSimpleName())) {
                redis.execute(
                        script("compensate-v2.lua", Long.class),
                        Arrays.asList(
                                "seckill:stock:" + voucherId,
                                buyers(voucherId),
                                reservation(orderId),
                                STREAM,
                                STREAM + ":dlq",
                                "seckill:order:" + voucherId),
                        String.valueOf(userId),
                        String.valueOf(orderId),
                        GROUP,
                        messageId,
                        e.getClass().getSimpleName(),
                        String.valueOf(voucherId));
                return;
            }
        }
        redis.execute(
                script("complete-v2.lua", Long.class),
                Arrays.asList(reservation(orderId), STREAM),
                GROUP,
                messageId);
    }

    @PreDestroy
    public void close() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(10, TimeUnit.SECONDS)) executor.shutdownNow();
        } catch (InterruptedException e) {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
