package com.example.webcast.dto;

public record DanmakuVo(
        Long id,
        Long roomId,
        Long userId,
        String nickname,
        Integer role,
        String content,
        Long ts
) {
}
