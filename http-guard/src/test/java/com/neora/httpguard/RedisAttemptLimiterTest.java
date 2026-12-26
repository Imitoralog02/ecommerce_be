package com.neora.httpguard;

import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="GUARD_REDIS_TEST_PORT",matches="[0-9]+")
class RedisAttemptLimiterTest {
    @Test void twoInstancesShareAtomicQuotaAndExpiryResetsIt() throws Exception {
        var connection=new LettuceConnectionFactory("127.0.0.1",Integer.parseInt(System.getenv("GUARD_REDIS_TEST_PORT")));
        connection.afterPropertiesSet();connection.start();
        var redis=new StringRedisTemplate(connection);
        String key="qa-hardening:"+UUID.randomUUID();
        try {
            var first=new RedisAttemptLimiter(redis);var second=new RedisAttemptLimiter(redis);
            try(var executor=Executors.newFixedThreadPool(8)) {
                var calls=new ArrayList<java.util.concurrent.Future<AttemptLimiter.Decision>>();
                for(int index=0;index<40;index++) {
                    final var instance=index%2==0?first:second;
                    calls.add(executor.submit(()->instance.acquire(key,5,30)));
                }
                long allowed=0;for(var call:calls)if(call.get().allowed())allowed++;
                assertThat(allowed).isEqualTo(5);
            }
            assertThat(redis.getExpire(key,TimeUnit.SECONDS)).isBetween(1L,30L);
            redis.expire(key,java.time.Duration.ofMillis(50));
            // Await real Redis expiry without timing an entire rate window.
            long end=System.nanoTime()+TimeUnit.SECONDS.toNanos(2);
            while(Boolean.TRUE.equals(redis.hasKey(key)) && System.nanoTime()<end)Thread.sleep(10);
            assertThat(first.acquire(key,5,30).allowed()).isTrue();
        } finally { redis.delete(key);connection.destroy(); }
    }
}
