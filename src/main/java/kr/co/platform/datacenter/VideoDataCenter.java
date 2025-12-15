package kr.co.platform.datacenter;

import kr.co.platform.domain.entity.Video;
import kr.co.platform.domain.repository.VideoRepository;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Instant;

@Configuration
public class VideoDataCenter {

//    @Bean
//    CommandLineRunner generateTestVideos(VideoRepository repository) {
//        return args -> {
//            if (repository.count() > 0) return;
//
//            generateLoadTestVideos(repository, 200_000);
//        };
//    }

//    private void generateLoadTestVideos(VideoRepository repository, int count) {
//        for (int i = 1; i <= count; i++) {
//            repository.save(new Video("video-" + i, Instant.now()));
//
//            if (i % 5000 == 0) {
//                System.out.println("generated videos: " + i);
//            }
//        }
//    }
}
