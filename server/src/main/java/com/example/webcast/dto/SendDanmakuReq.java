package com.example.webcast.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SendDanmakuReq(@NotBlank @Size(max = 50) String content) {
}
