package kr.co.platform.api.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import kr.co.platform.api.dto.VideoDto;
import kr.co.platform.domain.repository.VideoRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

@Slf4j
@Service
public class VideoFeedService {

    private static final String HOT_VIDEO_KEY  = "hot:feed:videos:v1";
    private static final String HOT_VIDEO_LOCK = "lock:hot:feed:videos:v1";

    private final VideoRepository videoRepository;
    //    private final StringRedisTemplate redis;
    private final ObjectMapper om = new ObjectMapper()
            .registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());

    private final StringRedisTemplate redisWrite;
    private final StringRedisTemplate redisRead;

    public VideoFeedService(VideoRepository videoRepository,
                            @Qualifier("redisWriteTemplate") StringRedisTemplate redisWrite,
                            @Qualifier("redisReadTemplate") StringRedisTemplate redisRead) {
        this.videoRepository = videoRepository;
        this.redisWrite = redisWrite;
        this.redisRead = redisRead;
    }

//    public List<VideoDto> getHotFeed() {
//        // 1) 캐시 조회 : 캐시가 이미 있으면 DB가 아닌 레디스에서 바로 반환
//        String cached = redis.opsForValue().get(HOT_VIDEO_KEY);
//        log.info("[cached: {}]", cached);
//
//        if (cached != null) {
//            log.info("[cache not null] : cache 확인 ");
//            return loadVideoListFromCache(cached);
//        }
//
//        log.info("[cache null]cache 없음");
//
//        // 2) 스탬피드 방지:  캐시가 없기 때문에 캐시 생성은 하나의 요청에만 위임하고 락을 걸어둠
//        boolean leader = tryLock(Duration.ofSeconds(3));
//
//        if (!leader) {
//            // 다른 요청이 캐시를 갱신 중일 수 있으니 -> 잠깐 기다렸다가 재조회
//
//            sleep(80);
//            String cached2 = redis.opsForValue().get(HOT_VIDEO_KEY);
//            if (cached2 != null) {
//                log.info("cache read: 멈췄다 캐시 조회");
//                return loadVideoListFromCache(cached2);
//            }
//
//        } else {
//            log.info("[cache build]");
//        }
//
//        // 3) DB 조회 : 위에서 캐신된 값이 없기 떄문에 db로 가서 캐시를 해야됨
//        List<VideoDto> videos = videoRepository.findHot100()
//                .stream().map(VideoDto::from).toList();
//
//        // 4) 캐시 저장 (고정 TTL)
//        writeCache(videos, Duration.ofSeconds(30));
//
//        if (leader) {
//            redis.delete(HOT_VIDEO_LOCK);
//            log.info("[leader delete]");
//        }
//
//        return videos;
//    }

    public List<VideoDto> getHotFeed() {

        // 1) 캐시 조회 : 캐시가 이미 있으면 DB가 아닌 레디스에서 바로 반환
        // 읽기(GET)는 redisRead로
        String cached = redisRead.opsForValue().get(HOT_VIDEO_KEY);
        log.info("[cached: {}]", cached);

        if (cached != null) {
            log.info("[cache not null] : cache 확인 ");
            return loadVideoListFromCache(cached);
        }

        log.info("[cache null]cache 없음");

        // 2) 스탬피드 방지:  캐시가 없기 때문에 캐시 생성은 하나의 요청에만 위임하고 락을 걸어둠
        // 락(SETNX)은 redisWrite로
        boolean leader = tryLock(Duration.ofSeconds(3));

        if (!leader) {
            // leader가 아니면 DB로 바로 가지 않고 캐시가 생길 때까지 짧게 대기

            int maxAttempts = 10;   // 최대 재시도 횟수 (약 300ms)
            long sleepMs = 30;      // 재시도 간격

            for (int i = 0; i < maxAttempts; i++) {
                sleep(sleepMs);

                // 재조회(GET)는 redisRead로
                String cached2 = redisRead.opsForValue().get(HOT_VIDEO_KEY);
                if (cached2 != null) {
                    log.info("cache read: 멈췄다 캐시 조회");
                    return loadVideoListFromCache(cached2);
                }
            }

            // 여기까지 왔다는 건 leader가 아직 캐시를 못 만들었거나 지연된 상황
            // DB 보호를 위해 fallback은 최후 1회만 허용
            log.warn("[cache wait timeout] fallback to DB once");
            return videoRepository.findHot100()
                    .stream().map(VideoDto::from).toList();
        }

        //  leader만 DB 조회 + 캐시 생성 담당
        try {
            log.info("[cache build]");

            // 3) DB 조회 : 위에서 캐신된 값이 없기 떄문에 db로 가서 캐시를 해야됨
            List<VideoDto> videos = videoRepository.findHot100()
                    .stream().map(VideoDto::from).toList();

            // 4) 캐시 저장: TTL + Jitter (애벌랜치 완화)
            int baseTtlSec = 30;
            int jitterSec  = ThreadLocalRandom.current().nextInt(0, 10);
            writeCache(videos, Duration.ofSeconds(baseTtlSec + jitterSec));

            return videos;
        } finally {
            // 5) 락 해제
            // 삭제(DEL)는 redisWrite로
            redisWrite.delete(HOT_VIDEO_LOCK);   // leader만 락 해제 보장
        }
    }

    private boolean tryLock(Duration ttl) {
        // 락은 redisWrite에서만
        Boolean ok = redisWrite.opsForValue().setIfAbsent(HOT_VIDEO_LOCK, "1", ttl);
        return Boolean.TRUE.equals(ok);
    }

    private void writeCache(List<VideoDto> result, Duration ttl) {
        try {
            String json = om.writeValueAsString(result);
            // 캐시 쓰기(SET)는 redisWrite로
            redisWrite.opsForValue().set(HOT_VIDEO_KEY, json, ttl);
            log.info("[cache write ok] key={}, ttlSec={}, len={}", HOT_VIDEO_KEY, ttl.toSeconds(), json.length());
        } catch (Exception e) {
            log.warn("[cache write fail] {}", e.getMessage(), e);
        }
    }

    private List<VideoDto> loadVideoListFromCache(String json) {
        try {
            return om.readValue(json, new TypeReference<List<VideoDto>>() {});
        } catch (Exception e) {
            // 캐시 깨졌으면 삭제 후 DB로
            // 캐시 삭제(DEL)는 redisWrite로
            redisWrite.delete(HOT_VIDEO_KEY);
            return videoRepository.findHot100().stream().map(VideoDto::from).toList();
        }
    }

    // ** 락 다른 방식으로
    private void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}
