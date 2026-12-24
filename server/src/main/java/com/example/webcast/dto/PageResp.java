package com.example.webcast.dto;

import java.util.List;

public record PageResp<T>(List<T> list, long total, int page, int size) {
}
