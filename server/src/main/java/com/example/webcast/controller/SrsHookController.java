package com.example.webcast.controller;

import com.example.webcast.service.RoomService;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * SRS HTTP callbacks (http_hooks). SRS expects HTTP 200 and {"code":0} to allow; non-zero to reject.
 */
@RestController
@RequestMapping("/api/srs/hooks")
/**
 * SRS 流媒体服务器 HTTP 回调接口（http_hooks）。
 * <p>
 * 无需 JWT 拦截（路径 /api/srs/hooks/** 在 WebConfig 中排除），由局域网内的 SRS 容器主动调用。
 * 约定：返回 HTTP 200 且 body 为 {@code {"code":0}} 表示允许推流/确认事件；返回非 0 code 则拒绝推流。
 */
public class SrsHookController {

    private final RoomService roomService;

    public SrsHookController(RoomService roomService) {
        this.roomService = roomService;
    }

    @PostMapping("/on_publish")
    public Map<String, Integer> onPublish(@RequestBody Map<String, Object> body) {
        // SRS 回调体里包含 app（应用名，这里固定 live）、stream（流名，如 room_12）、param（URL 查询串）
        String app = String.valueOf(body.getOrDefault("app", ""));
        String stream = String.valueOf(body.getOrDefault("stream", ""));
        String param = String.valueOf(body.getOrDefault("param", ""));
        // 严格限制只能在 live 应用下以 room_ 开头的流名，拒绝乱推垃圾流
        if (!"live".equals(app) || !stream.startsWith("room_")) {
            return Map.of("code", 1);
        }
        long roomId;
        try {
            roomId = Long.parseLong(stream.substring("room_".length()));
        } catch (NumberFormatException e) {
            return Map.of("code", 1);
        }
        String token = parseToken(param);
        boolean ok = roomService.onPublish(roomId, token);
        return Map.of("code", ok ? 0 : 1);
    }

    /** 推流断开回调：通知 RoomService 进入断流宽限计时，避免网络抖动导致房间闪退。 */
    @PostMapping("/on_unpublish")
    public Map<String, Integer> onUnpublish(@RequestBody Map<String, Object> body) {
        String stream = String.valueOf(body.getOrDefault("stream", ""));
        if (stream.startsWith("room_")) {
            try {
                roomService.onUnpublish(Long.parseLong(stream.substring("room_".length())));
            } catch (NumberFormatException ignored) {
                // ignore invalid stream name
            }
        }
        return Map.of("code", 0);
    }

    /** 从回调 param（如 "?token=abc123&..."）中解析出推流 token 参数值。 */
    private String parseToken(String param) {
        if (param == null) {
            return null;
        }
        for (String kv : param.split("&")) {
            String p = kv.startsWith("?") ? kv.substring(1) : kv;
            int idx = p.indexOf('=');
            if (idx > 0 && "token".equals(p.substring(0, idx))) {
                return p.substring(idx + 1);
            }
        }
        return null;
    }
}
