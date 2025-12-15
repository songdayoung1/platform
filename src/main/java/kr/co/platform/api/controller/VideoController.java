package kr.co.platform.api.controller;

import kr.co.platform.api.dto.VideoDto;
import kr.co.platform.api.service.VideoFeedService;
import kr.co.platform.domain.entity.Video;
import kr.co.platform.domain.repository.VideoRepository;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
public class VideoController {

    private final VideoRepository videoRepository;
    private final VideoFeedService videoFeedService;

    public VideoController(VideoRepository videoRepository, VideoFeedService videoFeedService) {
        this.videoRepository = videoRepository;
        this.videoFeedService = videoFeedService;
    }

//    // 단건 조회 (DB 경로 확인용)
//    @GetMapping("/videos/{id}")
//    public VideoDto get(@PathVariable Long id) {
//        Video v = videoRepository.findById(id).orElseThrow();
//        return VideoDto.from(v);
//    }

    // 핫 피드 (캐시 실험용)
    @GetMapping("/feeds/videos/hot")
    public List<VideoDto> hot() {
        return videoFeedService.getHotFeed();
    }
}
