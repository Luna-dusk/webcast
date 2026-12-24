package com.example.webcast.ws;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.webcast.common.BizException;
import com.example.webcast.common.ErrorCodes;
import com.example.webcast.dto.DanmakuVo;
import com.example.webcast.dto.GiftEventVo;
import com.example.webcast.entity.Room;
import com.example.webcast.mapper.RoomMapper;
import com.example.webcast.service.DanmakuService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 直播间 WebSocket 处理器（路径 /ws/live）：负责房间内实时弹幕收发、在线人数统计、
 * 进房提示、礼物广播以及直播状态广播。
 * <p>
 * 协议：JSON 文本帧，外层结构 {"type": "...", "data": {...}}。
 * 客户端上行支持 ping（心跳）和 danmaku（发弹幕）；
 * 服务端下行广播 danmaku、viewer_count、room_status、join、gift，以及定向发送 error。
 */
@Component
public class LiveWsHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(LiveWsHandler.class);

    private final ObjectMapper objectMapper;
    private final DanmakuService danmakuService;
    private final RoomMapper roomMapper;

    /** roomId -> 该房间所有在线 WebSocket 会话（使用 ConcurrentHashMap 与线程安全 Set，支持多线程并发广播） */
    private final Map<Long, Set<WebSocketSession>> roomSessions = new ConcurrentHashMap<>();
    /** sessionId -> roomId：连接断开时用于快速反查所属房间并从集合中移除 */
    private final Map<String, Long> sessionRoom = new ConcurrentHashMap<>();

    public LiveWsHandler(ObjectMapper objectMapper, DanmakuService danmakuService, RoomMapper roomMapper) {
        this.objectMapper = objectMapper;
        this.danmakuService = danmakuService;
        this.roomMapper = roomMapper;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws Exception {
        Long roomId = (Long) session.getAttributes().get("roomId");
        Long userId = (Long) session.getAttributes().get("userId");
        if (roomId == null || userId == null) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        Room room = roomMapper.selectById(roomId);
        if (room == null) {
            session.close(CloseStatus.POLICY_VIOLATION);
            return;
        }
        // 将新连接加入房间会话池，并记录会话 -> 房间映射
        roomSessions.computeIfAbsent(roomId, k -> ConcurrentHashMap.newKeySet()).add(session);
        sessionRoom.put(session.getId(), roomId);

        // 进房立即下发当前房间状态（若房间已结束，前端立刻弹出结束遮罩）
        sendTo(session, toJson(Map.of("type", "room_status", "data", Map.of("status", room.getStatus()))));
        // 更新并广播最新观看人数
        broadcastViewerCount(roomId);
        Object nickname = session.getAttributes().get("nickname");
        // 主播本人进入自己的直播间（主播端页面）不用广播「xxx 来了」
        boolean isAnchor = room.getAnchorId() != null && room.getAnchorId().equals(userId);
        if (nickname != null && !isAnchor) {
            broadcastJoin(roomId, String.valueOf(nickname));
        }
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) {
        Long roomId = (Long) session.getAttributes().get("roomId");
        Long userId = (Long) session.getAttributes().get("userId");
        if (roomId == null || userId == null) {
            return;
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(message.getPayload());
        } catch (Exception e) {
            return;
        }
        String type = root.path("type").asText();
        // 应用层心跳：回复 pong 保持连接活跃
        if ("ping".equals(type)) {
            sendTo(session, "{\"type\":\"pong\",\"data\":{}}");
            return;
        }
        if (!"danmaku".equals(type)) {
            return;
        }
        // 发送者身份 userId 只从服务端会话属性取，绝不信任客户端在 body 里自报的 userId/nickname
        String content = root.path("data").path("content").asText("");
        try {
            // 业务校验 + 落库，通过后立刻广播给本房间所有在线成员（包括发送者本人，统一回显）
            DanmakuVo vo = danmakuService.send(roomId, userId, content);
            broadcastDanmaku(vo);
        } catch (BizException e) {
            // 业务异常（如限流「发送太快了」、房间已结束）：只定向回复给发送者本人 error 消息，不广播
            sendError(session, e.getCode(), e.getMessage());
        } catch (Exception e) {
            log.warn("Failed to handle danmaku", e);
            sendError(session, ErrorCodes.SERVER_ERROR, "服务器内部错误");
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        Long roomId = sessionRoom.remove(session.getId());
        if (roomId == null) {
            return;
        }
        Set<WebSocketSession> sessions = roomSessions.get(roomId);
        if (sessions != null) {
            sessions.remove(session);
            if (sessions.isEmpty()) {
                roomSessions.remove(roomId);
            }
        }
        // 有观众离线后重新统计并广播观看人数
        broadcastViewerCount(roomId);
    }

    /** 将弹幕 VO 组装为标准 JSON 协议广播到对应房间（仅广播本房间会话，房间之间互不影响）。 */
    public void broadcastDanmaku(DanmakuVo vo) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", vo.id());
        data.put("roomId", vo.roomId());
        data.put("userId", vo.userId());
        data.put("nickname", vo.nickname());
        data.put("role", vo.role());
        data.put("content", vo.content());
        data.put("ts", vo.ts());
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("type", "danmaku");
        root.put("data", data);
        broadcast(vo.roomId(), toJson(root));
    }

    public void broadcastRoomStatus(Long roomId, int status) {
        broadcast(roomId, toJson(Map.of("type", "room_status", "data", Map.of("status", status))));
    }

    public void broadcastJoin(Long roomId, String nickname) {
        broadcast(roomId, toJson(Map.of("type", "join", "data", Map.of("nickname", nickname))));
    }

    public void broadcastGift(GiftEventVo gift) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("id", gift.id());
        data.put("roomId", gift.roomId());
        data.put("userId", gift.userId());
        data.put("nickname", gift.nickname());
        data.put("giftId", gift.giftId());
        data.put("giftName", gift.giftName());
        data.put("giftIcon", gift.giftIcon());
        data.put("price", gift.price());
        data.put("count", gift.count());
        data.put("ts", gift.ts());
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("type", "gift");
        root.put("data", data);
        broadcast(gift.roomId(), toJson(root));
    }

    /** 统计在线观众数、落库 t_room.viewer_count 并向房间全员广播 viewer_count。 */
    private void broadcastViewerCount(Long roomId) {
        int count = countViewers(roomId);
        try {
            roomMapper.update(null, new LambdaUpdateWrapper<Room>()
                    .eq(Room::getId, roomId)
                    .set(Room::getViewerCount, count));
        } catch (Exception e) {
            log.warn("Failed to update viewer count for room {}: {}", roomId, e.getMessage());
        }
        broadcast(roomId, toJson(Map.of("type", "viewer_count", "data", Map.of("count", count))));
    }

    private int countViewers(Long roomId) {
        Set<WebSocketSession> sessions = roomSessions.get(roomId);
        if (sessions == null || sessions.isEmpty()) {
            return 0;
        }
        Room room = roomMapper.selectById(roomId);
        Long anchorId = room == null ? null : room.getAnchorId();
        Set<Long> viewers = new HashSet<>();
        for (WebSocketSession s : sessions) {
            Long uid = (Long) s.getAttributes().get("userId");
            // 主播本人不计入观看人数；用 HashSet 按 userId 去重（同一用户开两个连接也只算 1 人）
            if (uid != null && !uid.equals(anchorId)) {
                viewers.add(uid);
            }
        }
        return viewers.size();
    }

    private void broadcast(Long roomId, String json) {
        Set<WebSocketSession> sessions = roomSessions.get(roomId);
        if (sessions == null || sessions.isEmpty()) {
            return;
        }
        TextMessage message = new TextMessage(json);
        for (WebSocketSession s : sessions) {
            if (!s.isOpen()) {
                continue;
            }
            try {
                // 对单个 WebSocketSession 加对象锁串行发送，防止多线程并发调用 sendMessage 抛出并发写异常
                synchronized (s) {
                    s.sendMessage(message);
                }
            } catch (Exception e) {
                // 单个客户端连接异常不影响房间内其他成员的广播
                log.debug("WebSocket send failed: {}", e.getMessage());
            }
        }
    }

    private void sendTo(WebSocketSession session, String json) {
        if (session == null || !session.isOpen()) {
            return;
        }
        try {
            synchronized (session) {
                session.sendMessage(new TextMessage(json));
            }
        } catch (Exception e) {
            log.debug("WebSocket send failed: {}", e.getMessage());
        }
    }

    private void sendError(WebSocketSession session, int code, String msg) {
        sendTo(session, toJson(Map.of("type", "error", "data", Map.of("code", code, "msg", msg))));
    }

    private String toJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }
}
