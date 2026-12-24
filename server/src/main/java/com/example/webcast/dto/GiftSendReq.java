package com.example.webcast.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;

public record GiftSendReq(
        @NotBlank String giftId,
        @Min(1) @Max(99) Integer count
) {
}
