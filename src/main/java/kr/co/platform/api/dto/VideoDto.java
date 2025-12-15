package kr.co.platform.api.dto;

import kr.co.platform.domain.entity.Video;

import java.time.Instant;

public record VideoDto(Long id, String title, Instant createdAt) {
    public static VideoDto from(Video v) {
        return new VideoDto(v.getId(), v.getTitle(), v.getCreatedAt());
    }
}