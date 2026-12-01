package com.javaee.common.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** Boot4 CacheAutoConfigurationTests#redisCacheExplicit, exercising our actual @EnableCaching config. */
class CacheBootstrapTest {
    @Test void sharedRedisConfigurationCanStartWithTheBoot4CacheModule() throws Exception {
        new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(Class.forName("org.springframework.boot.cache.autoconfigure.CacheAutoConfiguration")))
            .withUserConfiguration(RedisConfig.class)
            .withBean(RedisConnectionFactory.class,()->mock(RedisConnectionFactory.class))
            .withPropertyValues("spring.cache.type=redis")
            .run(context->assertThat(context).hasNotFailed().hasSingleBean(RedisCacheManager.class));
    }
}
