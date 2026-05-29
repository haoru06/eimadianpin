package com.hmdp.utils;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class RedisData {
    // 直接用毫秒时间戳存过期时间，避免序列化问题
    private LocalDateTime expireTime;
    private Object data;
}