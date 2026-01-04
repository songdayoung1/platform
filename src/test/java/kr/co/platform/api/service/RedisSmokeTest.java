package kr.co.platform.api.service;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

class RedisSmokeTest {

    @Test
    void redis_ping_and_set_get() {
        LettuceConnectionFactory cf = new LettuceConnectionFactory("localhost", 6380);
        cf.setDatabase(0);
        cf.afterPropertiesSet();

        StringRedisTemplate redis = new StringRedisTemplate(cf);
        redis.afterPropertiesSet();

        // 1) 연결 확인 (여기서 터지면 "Standalone이 안 됨"의 정체가 바로 나옴)
        String pong = redis.getConnectionFactory().getConnection().ping();
        Assertions.assertEquals("PONG", pong);

        // 2) 쓰기/읽기 확인
        redis.opsForValue().set("from-standalone", "1");
        Assertions.assertEquals("1", redis.opsForValue().get("from-standalone"));
    }
}
