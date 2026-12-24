package com.example.webcast.dto;

public record GiftEventVo(
        Long id,
        Long roomId,
        Long userId,
        String nickname,
        String giftId,
        String giftName,
        String giftIcon,
        Integer price,
        Integer count,
        Long ts
) {
}
