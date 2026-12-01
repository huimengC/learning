package com.hmdp.infrastructure.cache;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.listener.ChannelTopic;
import org.springframework.data.redis.listener.RedisMessageListenerContainer;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ThreadPoolExecutor;

/** yudao RedisMQConsumerAutoConfiguration pub/sub; RuoYi ThreadPoolConfig. */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(ShopCacheProperties.class)
public class ShopCacheConfiguration {
    @Bean
    public ThreadPoolTaskExecutor shopCacheExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(10);
        executor.setQueueCapacity(1000);
        executor.setThreadNamePrefix("shop-cache-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(10);
        return executor;
    }

    @Bean
    public RedisMessageListenerContainer shopCacheInvalidationListener(StringRedisTemplate redis, ShopCache cache) {
        RedisMessageListenerContainer container = new RedisMessageListenerContainer();
        container.setConnectionFactory(redis.getRequiredConnectionFactory());
        container.addMessageListener((message, pattern) -> cache.invalidateLocal(
                Long.parseLong(new String(message.getBody(), StandardCharsets.UTF_8))),
                new ChannelTopic(ShopCache.INVALIDATION_CHANNEL));
        return container;
    }
}
