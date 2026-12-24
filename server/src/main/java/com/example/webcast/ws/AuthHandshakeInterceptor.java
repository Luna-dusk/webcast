package com.example.webcast.ws;

import com.example.webcast.entity.User;
import com.example.webcast.mapper.RoomMapper;
import com.example.webcast.mapper.UserMapper;
import com.example.webcast.util.JwtUtil;
import org.springframework.http.HttpStatus;
import org.springframework.http.server.ServerHttpRequest;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import org.springframework.web.socket.WebSocketHandler;
import org.springframework.web.socket.server.HandshakeInterceptor;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.Map;

@Component
/**
 * WebSocket 握手鉴权拦截器。
 * <p>
 * WebSocket 握手本质上是一次 HTTP GET Upgrade 请求，客户端（OkHttp/浏览器）在 URL 中携带参数：
 * {@code ws://host:8081/ws/live?token=<JWT>&roomId=<房间ID>}。
 * 本拦截器在升级协议之前完成：解析 JWT 得到 userId -> 校验用户和房间是否存在 ->
 * 把 userId、roomId、nickname 放入 session 属性，后续收发消息直接从会话属性取身份（不可伪造）。
 */
public class AuthHandshakeInterceptor implements HandshakeInterceptor {

    private final JwtUtil jwtUtil;
    private final RoomMapper roomMapper;
    private final UserMapper userMapper;

    public AuthHandshakeInterceptor(JwtUtil jwtUtil, RoomMapper roomMapper, UserMapper userMapper) {
        this.jwtUtil = jwtUtil;
        this.roomMapper = roomMapper;
        this.userMapper = userMapper;
    }

    @Override
    public boolean beforeHandshake(ServerHttpRequest request, ServerHttpResponse response,
                                   WebSocketHandler wsHandler, Map<String, Object> attributes) {
        URI uri = request.getURI();
        MultiValueMap<String, String> params = UriComponentsBuilder.fromUri(uri).build().getQueryParams();
        // 1. 从 URL 查询参数中获取 token 和 roomId
        String token = params.getFirst("token");
        String roomIdStr = params.getFirst("roomId");

        // 2. 校验 JWT 签名与有效期，解析出唯一用户标识 userId
        Long userId = token == null ? null : jwtUtil.parseUserId(token);
        Long roomId = null;
        try {
            roomId = roomIdStr == null ? null : Long.parseLong(roomIdStr);
        } catch (NumberFormatException ignored) {
            // roomId 格式不是数字时按无效处理（保持 null）
        }
        // 3. 校验用户真实存在且目标房间存在，否则拒绝升级（返回 HTTP 401）
        User user = userId == null ? null : userMapper.selectById(userId);
        if (user == null || roomId == null || roomMapper.selectById(roomId) == null) {
            response.setStatusCode(HttpStatus.UNAUTHORIZED);
            return false;
        }
        // 4. 握手通过：把身份与房间信息存入 WebSocket 会话属性，贯穿连接整个生命周期
        attributes.put("userId", userId);
        attributes.put("roomId", roomId);
        attributes.put("nickname", user.getNickname());
        return true;
    }

    @Override
    public void afterHandshake(ServerHttpRequest request, ServerHttpResponse response,
                               WebSocketHandler wsHandler, Exception exception) {
        // nothing to do
    }
}
