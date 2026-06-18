package com.hmdp.config;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class RedissonConfig {

    @Bean
    public RedissonClient redissonClient(){
        Config config = new Config();
        // 本地 Redis + 你的密码
        config.useSingleServer()
                .setAddress("redis://127.0.0.1:6379")  // 用 127.0.0.1 比 localhost 更稳
                .setPassword("123456"); // 你的 Redis 密码

        return Redisson.create(config);
    }
}