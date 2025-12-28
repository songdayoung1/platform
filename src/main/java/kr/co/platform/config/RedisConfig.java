package kr.co.platform.config;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

@Configuration
public class RedisConfig {

    // write(master) connection factory
    @Bean(name = "redisWriteConnectionFactory")
    @Primary // [추가] 기본 RedisConnectionFactory로 취급(기존 코드 충돌 방지)
    public RedisConnectionFactory redisWriteConnectionFactory() {
        RedisStandaloneConfiguration cfg = new RedisStandaloneConfiguration("localhost", 6379);
        cfg.setDatabase(0);
        return new LettuceConnectionFactory(cfg);
    }

    // write(master) template
    @Bean(name = "redisWriteTemplate")
    @Primary // [추가] 기존 StringRedisTemplate 주입이 있으면 이게 기본으로 들어가게
    public StringRedisTemplate redisWriteTemplate(
            @Qualifier("redisWriteConnectionFactory") RedisConnectionFactory cf
    ) {
        return new StringRedisTemplate(cf);
    }

    // read(replica) connection factory
    @Bean(name = "redisReadConnectionFactory")
    public RedisConnectionFactory redisReadConnectionFactory() {
        RedisStandaloneConfiguration cfg = new RedisStandaloneConfiguration("localhost", 6380);
        cfg.setDatabase(0);
        return new LettuceConnectionFactory(cfg);
    }

    // read(replica) template
    @Bean(name = "redisReadTemplate")
    public StringRedisTemplate redisReadTemplate(
            @Qualifier("redisReadConnectionFactory") RedisConnectionFactory cf
    ) {
        return new StringRedisTemplate(cf);
    }
}
