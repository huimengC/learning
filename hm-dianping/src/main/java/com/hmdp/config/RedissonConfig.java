package com.hmdp.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.boot.data.redis.autoconfigure.DataRedisProperties;
import org.springframework.util.StringUtils;

@Configuration
public class RedissonConfig {

    @Bean(destroyMethod = "shutdown")
    public RedissonClient redissonClient(DataRedisProperties properties){
        // 配置
        Config config = new Config();
        config.useSingleServer().setAddress((properties.getSsl().isEnabled() ? "rediss://" : "redis://")
                + properties.getHost() + ":" + properties.getPort())
                .setDatabase(properties.getDatabase()).setPassword(
                        StringUtils.hasText(properties.getPassword()) ? properties.getPassword() : null);
        // 创建RedissonClient对象
        return Redisson.create(config);
    }
}
