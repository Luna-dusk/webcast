package com.example.webcast.dto;

import jakarta.validation.constraints.Size;

public record UpdateProfileReq(
        @Size(min = 3, max = 32) String username,
        @Size(max = 32) String nickname
) {
}
