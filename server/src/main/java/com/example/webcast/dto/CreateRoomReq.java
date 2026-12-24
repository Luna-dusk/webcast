package com.example.webcast.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateRoomReq(
        @NotBlank @Size(min = 1, max = 64) String title,
        @Size(max = 255) String coverUrl
) {
}
