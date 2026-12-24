package com.example.webcast.dto;

public record CreateRoomResp(Long roomId, String streamName, String pushUrl, String flvUrl, String hlsUrl) {
}
