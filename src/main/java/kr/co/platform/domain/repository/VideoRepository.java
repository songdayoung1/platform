package kr.co.platform.domain.repository;

import kr.co.platform.domain.entity.Video;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VideoRepository extends JpaRepository<Video, Long> {

    default List<Video> findHot100() {
        return findAll(PageRequest.of(0, 100)).getContent();
    }
}