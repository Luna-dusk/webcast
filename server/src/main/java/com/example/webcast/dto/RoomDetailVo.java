package com.example.webcast.dto;

public record RoomDetailVo(
        Long id,
        String title,
        String coverUrl,
        Long anchorId,
        String anchorNickname,
        String anchorAvatar,
        Integer viewerCount,
        Integer status,
        String streamName,
        String hlsUrl,
        String flvUrl,
        Boolean followed,
        Long anchorFollowerCount
) {
}
