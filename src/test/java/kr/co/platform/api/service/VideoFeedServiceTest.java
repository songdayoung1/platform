package kr.co.platform.api.service;

import kr.co.platform.domain.entity.Video;
import kr.co.platform.domain.repository.VideoRepository;
import org.junit.jupiter.api.*;
import org.mockito.Mockito;
import org.springframework.data.redis.connection.RedisSentinelConfiguration;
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

    // ✅ Sentinel 설정값
    private static final String MASTER_NAME = "mymaster";
    private static final int DB_INDEX = 0;

    // ✅ 로컬 포트 매핑된 Sentinel들
    private static final String SENTINEL_HOST = "localhost";
    private static final int SENTINEL_1_PORT = 26379;
    private static final int SENTINEL_2_PORT = 26380;
    private static final int SENTINEL_3_PORT = 26381;


//    @BeforeEach
//    void setUp() {
//        // ✅ master(write)
//        LettuceConnectionFactory writeCf = new LettuceConnectionFactory("localhost", 6380);
//        writeCf.setDatabase(0);
//        writeCf.afterPropertiesSet();
//
//        redisWrite = new StringRedisTemplate(writeCf);
//        redisWrite.afterPropertiesSet();
//
//        // ✅ replica(read)
//        LettuceConnectionFactory readCf = new LettuceConnectionFactory("localhost", 6380);
//        readCf.setDatabase(0);
//        readCf.afterPropertiesSet();
//
//        redisRead = new StringRedisTemplate(readCf);
//        redisRead.afterPropertiesSet();
//
//        // 연결 확인
//        Assertions.assertEquals("PONG", redisWrite.getConnectionFactory().getConnection().ping());
//        Assertions.assertEquals("PONG", redisRead.getConnectionFactory().getConnection().ping());
//
//        // ✅ DB는 Mockito mock
//        videoRepository = Mockito.mock(VideoRepository.class);
//
//        // ✅ 서비스는 직접 new (read/write 분리 주입)
//        videoFeedService = new VideoFeedService(videoRepository, redisWrite, redisRead);
//
//        // 캐시/락 초기화는 master에서
//        redisWrite.delete(HOT_VIDEO_KEY);
//        redisWrite.delete(HOT_VIDEO_LOCK);
//
//        // DB 더미
//        List<Video> dummy = IntStream.range(0, 100)
//                .mapToObj(i -> new Video("video-" + i, Instant.now().minusSeconds(i)))
//                .toList();
//
//        Mockito.when(videoRepository.findHot100()).thenReturn(dummy);
//    }

    @BeforeEach
    void setUp() {
        // 1) 현재 살아있는 Redis master 포트 자동 판별
        int masterPort = currentMasterPort();
        System.out.println("[TEST] current redis master port = " + masterPort);

        // 2) master(write) 연결 / LettuceConnectionFactory - 레디스 연결
        LettuceConnectionFactory writeCf =
                new LettuceConnectionFactory("localhost", masterPort);
        writeCf.setDatabase(0);
        writeCf.afterPropertiesSet();

        redisWrite = new StringRedisTemplate(writeCf);
        redisWrite.afterPropertiesSet();

        // 3) read도 동일 master로 (failover 상태에서는 replica 의미 없음)
        LettuceConnectionFactory readCf =
                new LettuceConnectionFactory("localhost", masterPort);
        readCf.setDatabase(0);
        readCf.afterPropertiesSet();

        redisRead = new StringRedisTemplate(readCf);
        redisRead.afterPropertiesSet();

        // 4) 연결 확인 (여기서 터지면 Redis 환경 문제)
        Assertions.assertEquals(
                "PONG",
                redisWrite.getConnectionFactory().getConnection().ping()
        );
        Assertions.assertEquals(
                "PONG",
                redisRead.getConnectionFactory().getConnection().ping()
        );

        // 5) DB Repository mock
        videoRepository = Mockito.mock(VideoRepository.class);

        // 6) 서비스 직접 생성 (read/write 분리 주입)
        videoFeedService =
                new VideoFeedService(videoRepository, redisWrite, redisRead);

        // 7) 캐시 / 락 초기화 (항상 master에서)
        redisWrite.delete(HOT_VIDEO_KEY);
        redisWrite.delete(HOT_VIDEO_LOCK);

        // 8) DB 더미 데이터 준비
        List<Video> dummy = IntStream.range(0, 100)
                .mapToObj(i ->
                        new Video("video-" + i, Instant.now().minusSeconds(i))
                )
                .toList();

        Mockito.when(videoRepository.findHot100()).thenReturn(dummy);
    }



    private LettuceConnectionFactory sentinelMasterCf() {
        RedisSentinelConfiguration conf = new RedisSentinelConfiguration()
                .master(MASTER_NAME)
                .sentinel(SENTINEL_HOST, SENTINEL_1_PORT)
                .sentinel(SENTINEL_HOST, SENTINEL_2_PORT)
                .sentinel(SENTINEL_HOST, SENTINEL_3_PORT);

        LettuceConnectionFactory cf = new LettuceConnectionFactory(conf);
        cf.setDatabase(DB_INDEX);
        cf.afterPropertiesSet();
        return cf;
    }

    // 사용 가능한 포트 수동으로 확인해서 canPing에서 연결
    private int currentMasterPort() {
        if (canPing(6379)) return 6379;
        if (canPing(6380)) return 6380;
        throw new IllegalStateException(
                "No Redis master reachable on localhost:6379 or 6380"
        );
    }

    private boolean canPing(int port) {
        try {
            LettuceConnectionFactory cf =
                    new LettuceConnectionFactory("localhost", port);
            cf.setDatabase(0);
            cf.afterPropertiesSet();

            StringRedisTemplate t = new StringRedisTemplate(cf);
            t.afterPropertiesSet();

            return "PONG".equals(
                    t.getConnectionFactory().getConnection().ping()
            );
        } catch (Exception e) {
            return false;
        }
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
        int concurrency = 200; // 동시 200명 호출 getHotFeed
        int poolSize = 64;

        // 스탬피드가 있으면 200명이 다 DB 때림
        // 스탬피드가 없으면 단 1명만 락 잡고 DB 조회 + 캐시 생성 / 나머지는 기다리거나 캐시를 바로 읽음
        ExecutorService pool = Executors.newFixedThreadPool(poolSize);
        CountDownLatch start = new CountDownLatch(1);

        // 200개의 Future가 만들어짐
        // 각 Future는 출발 신호 받고 getHotFeed() 호출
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

        // 만약 락이 꼬이거나 무한대기하면 여기서 터짐
        // 각 스레드(요청)가 20초 안에 끝남.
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
