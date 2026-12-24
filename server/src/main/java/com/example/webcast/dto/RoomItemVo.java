package com.example.webcast.dto;

public record RoomItemVo(
        Long id,
        String title,
        String coverUrl,
        Long anchorId,
        String anchorNickname,
        String anchorAvatar,
        Integer viewerCount,
        Integer status,
        String hlsUrl,
        String flvUrl
) {
}
