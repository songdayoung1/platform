package kr.co.platform.api.service;

import kr.co.platform.domain.entity.Video;
import kr.co.platform.domain.repository.VideoRepository;
import org.junit.jupiter.api.*;
import org.mockito.Mockito;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.stream.IntStream;

class VideoFeedServiceTest {

    private VideoFeedService videoFeedService;

    private StringRedisTemplate redisWrite; // master(6379)
    private StringRedisTemplate redisRead;  // replica(6380)

    private VideoRepository videoRepository;

    private static final String HOT_VIDEO_KEY  = "hot:feed:videos:v1";
    private static final String HOT_VIDEO_LOCK = "lock:hot:feed:videos:v1";

    @BeforeEach
    void setUp() {
        // ✅ master(write)
        LettuceConnectionFactory writeCf = new LettuceConnectionFactory("localhost", 6379);
        writeCf.setDatabase(0);
        writeCf.afterPropertiesSet();

        redisWrite = new StringRedisTemplate(writeCf);
        redisWrite.afterPropertiesSet();

        // ✅ replica(read)
        LettuceConnectionFactory readCf = new LettuceConnectionFactory("localhost", 6380);
        readCf.setDatabase(0);
        readCf.afterPropertiesSet();

        redisRead = new StringRedisTemplate(readCf);
        redisRead.afterPropertiesSet();

        // 연결 확인
        Assertions.assertEquals("PONG", redisWrite.getConnectionFactory().getConnection().ping());
        Assertions.assertEquals("PONG", redisRead.getConnectionFactory().getConnection().ping());

        // ✅ DB는 Mockito mock
        videoRepository = Mockito.mock(VideoRepository.class);

        // ✅ 서비스는 직접 new (read/write 분리 주입)
        videoFeedService = new VideoFeedService(videoRepository, redisWrite, redisRead);

        // 캐시/락 초기화는 master에서
        redisWrite.delete(HOT_VIDEO_KEY);
        redisWrite.delete(HOT_VIDEO_LOCK);

        // DB 더미
        List<Video> dummy = IntStream.range(0, 100)
                .mapToObj(i -> new Video("video-" + i, Instant.now().minusSeconds(i)))
                .toList();

        Mockito.when(videoRepository.findHot100()).thenReturn(dummy);
    }

    @Test
    void hotFeed_1000_calls_should_use_cache() {
        for (int i = 0; i < 1000; i++) {
            videoFeedService.getHotFeed();
        }

        // ✅ 캐시 존재/TTL 확인은 master에서 보는 게 안전 (복제 지연 때문)
        String cached = redisWrite.opsForValue().get(HOT_VIDEO_KEY);
        Assertions.assertNotNull(cached, "캐시가 생성되지 않았음: " + HOT_VIDEO_KEY);

        Long ttl = redisWrite.getExpire(HOT_VIDEO_KEY);
        Assertions.assertTrue(ttl != null && ttl > 0,
                "TTL 비정상: " + ttl + " (키 없음:-2, 만료없음:-1)");

        long dbCalls = countFindHot100Calls();
        Assertions.assertTrue(dbCalls <= 5, "DB 호출 과다: " + dbCalls);
    }

    @Test
    void hotFeed_concurrent_200_should_not_stampede() throws Exception {
        int concurrency = 200;
        int poolSize = 64;

        ExecutorService pool = Executors.newFixedThreadPool(poolSize);
        CountDownLatch start = new CountDownLatch(1);

        List<Future<?>> futures = new ArrayList<>(concurrency);

        // 캐시/락 초기화는 master에서
        redisWrite.delete(HOT_VIDEO_KEY);
        redisWrite.delete(HOT_VIDEO_LOCK);

        for (int i = 0; i < concurrency; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                videoFeedService.getHotFeed();
                return null;
            }));
        }

        start.countDown();

        for (Future<?> f : futures) {
            f.get(20, TimeUnit.SECONDS);
        }

        pool.shutdownNow();

        // ✅ 캐시 확인은 master에서(복제 지연 때문에 read에서 바로 안 보일 수 있음)
        Assertions.assertNotNull(redisWrite.opsForValue().get(HOT_VIDEO_KEY));

        long dbCalls = countFindHot100Calls();
        Assertions.assertTrue(dbCalls <= 5, "DB 호출 과다: " + dbCalls);
    }

    private long countFindHot100Calls() {
        return Mockito.mockingDetails(videoRepository)
                .getInvocations()
                .stream()
                .filter(inv -> inv.getMethod().getName().equals("findHot100"))
                .count();
    }
}
