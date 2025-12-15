package kr.co.platform.api.service;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import kr.co.platform.api.dto.VideoDto;
import kr.co.platform.domain.repository.VideoRepository;
import lombok.extern.slf4j.Slf4j;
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
    private final StringRedisTemplate redis;
    private final ObjectMapper om = new ObjectMapper().registerModule(new com.fasterxml.jackson.datatype.jsr310.JavaTimeModule());


    public VideoFeedService(VideoRepository videoRepository, StringRedisTemplate redis) {
        this.videoRepository = videoRepository;
        this.redis = redis;
    }

    public List<VideoDto> getHotFeed() {
        // 1) 캐시 조회 : 캐시가 이미 있으면 DB가 아닌 레디스에서 바로 반환
        String cached = redis.opsForValue().get(HOT_VIDEO_KEY);
        log.info("[cached: {}]", cached);

        if (cached != null) {
            log.info("[cache not null] : cache 확인 ");
            return loadVideoListFromCache(cached);
        }

        log.info("[cache null]cache 없음");

        // 2) 스탬피드 방지:  캐시가 없기 때문에 캐시 생성은 하나의 요청에만 위임하고 락을 걸어둠
        boolean leader = tryLock(Duration.ofSeconds(3));

        if (!leader) {
            // 다른 요청이 캐시를 갱신 중일 수 있으니 -> 잠깐 기다렸다가 재조회

            sleep(80);
            String cached2 = redis.opsForValue().get(HOT_VIDEO_KEY);
            if (cached2 != null) {
                log.info("cache read: 멈췄다 캐시 조회");
                return loadVideoListFromCache(cached2);
            }

        } else {
            log.info("[cache build]");
        }

        sleep(300);
        // 3) DB 조회 : 위에서 캐신된 값이 없기 떄문에 db로 가서 캐시를 해야됨
        List<VideoDto> videos = videoRepository.findHot100()
                .stream().map(VideoDto::from).toList();

        // 4) 캐시 저장 (고정 TTL)
        writeCache(videos, Duration.ofSeconds(30));

        if (leader) {
            redis.delete(HOT_VIDEO_LOCK);
            log.info("[leader delete]");
        }

        return videos;
    }

//    public List<VideoDto> getHotFeed() {
//        // 1) 캐시 조회 : 캐시가 이미 있으면 DB가 아닌 레디스에서 바로 반환
//        String cached = redis.opsForValue().get(HOT_VIDEO_KEY);
//        log.info("[cached: {}]", cached);
//        if (cached != null) {
//            log.info("[cache not null] : cache 확인 ");
//            return readListOrFallback(cached);
//        }
//
//        log.info("[cache null ]cache 없음");
//
//        // 2) 스탬피드 방지 : 캐시가 없기 때문에 캐시 생성은 하나의 요청에만 위임하고 락을 걸어둠
//        boolean leader = tryLock(Duration.ofSeconds(3));
//        log.info("[leader: {}]", leader);
//
//        if (!leader) {
//            // 다른 요청이 캐시를 갱신 중일 수 있으니 -> 잠깐 기다렸다가 재조회
//
//            sleep(80);
//            String cached2 = redis.opsForValue().get(HOT_VIDEO_KEY);
//            if (cached2 != null) {
//                return readListOrFallback(cached2);
//            }
//        }
//
//        // 3) DB 조회 : 위에서 캐신된 값이 없기 떄문에 db로 가서 캐시를 해야됨
//        List<VideoDto> getVideo = videoRepository.findHot100().stream().map(VideoDto::from).toList();
//        log.info("[getVideo: {}]", getVideo);
//
//
//        // 4) 캐시 저장: TTL + Jitter (애벌랜치 완화)
//        int baseTtlSec = 30;
//        int jitterSec  = ThreadLocalRandom.current().nextInt(0, 10);
//        writeCache(getVideo, Duration.ofSeconds(baseTtlSec + jitterSec));
//
//        // 5) 락 해제
//        if (leader) redis.delete(HOT_VIDEO_LOCK);
//
//        return getVideo;
//    }

    private boolean tryLock(Duration ttl) {
        Boolean ok = redis.opsForValue().setIfAbsent(HOT_VIDEO_LOCK, "1", ttl);
        return Boolean.TRUE.equals(ok);
    }

    private void writeCache(List<VideoDto> result, Duration ttl) {
        try {
            String json = om.writeValueAsString(result);
            redis.opsForValue().set(HOT_VIDEO_KEY, json, ttl);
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
            redis.delete(HOT_VIDEO_KEY);
            return videoRepository.findHot100().stream().map(VideoDto::from).toList();
        }
    }

    private void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException ignored) {}
    }
}