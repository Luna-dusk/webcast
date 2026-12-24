package com.example.webcast.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.webcast.common.BizException;
import com.example.webcast.common.ErrorCodes;
import com.example.webcast.dto.DanmakuVo;
import com.example.webcast.entity.Danmaku;
import com.example.webcast.entity.Room;
import com.example.webcast.entity.User;
import com.example.webcast.mapper.DanmakuMapper;
import com.example.webcast.mapper.RoomMapper;
import com.example.webcast.mapper.UserMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 弹幕业务服务：负责弹幕内容校验、防刷限流、身份判定（主播/观众）、落库持久化与历史查询。
 * 本类只负责「业务校验与数据落库」，实时广播由上层（LiveWsHandler / RoomController）完成。
 */
@Service
public class DanmakuService {

    // 弹幕安全与性能限制：单条最长 50 字、同一用户两次发送间隔不得小于 500ms（防刷屏限流）
    private static final int MAX_CONTENT_LENGTH = 50;
    private static final long MIN_INTERVAL_MILLIS = 500L;

    private final RoomMapper roomMapper;
    private final UserMapper userMapper;
    private final DanmakuMapper danmakuMapper;
    private final Map<Long, Long> lastSendAt = new ConcurrentHashMap<>();

    public DanmakuService(RoomMapper roomMapper, UserMapper userMapper, DanmakuMapper danmakuMapper) {
        this.roomMapper = roomMapper;
        this.userMapper = userMapper;
        this.danmakuMapper = danmakuMapper;
    }

    /**
     * 发送一条弹幕：依次做非空/长度校验 -> 房间状态校验 -> 500ms 频率限流 -> 角色判定 -> 写库 t_danmaku。
     *
     * @param roomId     房间 ID（来自 WebSocket 会话或 URL 路径）
     * @param userId     发送者唯一 ID（来自已鉴权的 WebSocket session 属性或 JWT，客户端无法伪造）
     * @param rawContent 弹幕原始文本（客户端只传 content，不传昵称和角色）
     */
    public DanmakuVo send(Long roomId, Long userId, String rawContent) {
        String content = rawContent == null ? "" : rawContent.trim();
        // 1. 内容非空与长度限制
        if (content.isEmpty()) {
            throw new BizException(ErrorCodes.BAD_REQUEST, "弹幕内容不能为空");
        }
        if (content.length() > MAX_CONTENT_LENGTH) {
            throw new BizException(ErrorCodes.BAD_REQUEST, "弹幕不能超过" + MAX_CONTENT_LENGTH + "个字");
        }
        // 2. 房间存在性 & 是否正在直播中（已结束的房间禁止继续刷弹幕）
        Room room = roomMapper.selectById(roomId);
        if (room == null) {
            throw new BizException(ErrorCodes.ROOM_NOT_FOUND, "房间不存在");
        }
        if (room.getStatus() == null || room.getStatus() != Room.STATUS_LIVE) {
            throw new BizException(ErrorCodes.ROOM_ENDED, "直播已结束");
        }
        // 3. 单用户频率限流：500ms 内重复发送直接拒绝并返回 42901「发送太快了」
        long now = System.currentTimeMillis();
        Long last = lastSendAt.get(userId);
        if (last != null && now - last < MIN_INTERVAL_MILLIS) {
            throw new BizException(ErrorCodes.TOO_MANY_REQUESTS, "发送太快了");
        }
        lastSendAt.put(userId, now);

        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ErrorCodes.USER_NOT_FOUND, "用户不存在");
        }
        // 4. 身份按房间判断：本房间的房主才是「主播」，其他人（包括其他主播账号串房）都是「观众」
        int role = room.getAnchorId().equals(userId) ? 1 : 0;

        // 5. 写入 t_danmaku 持久化：存 user_id 作为归属外键，同时冗余存储 nickname 和 role 的「发送时快照」
        //    （即使以后用户改了昵称或账号角色，历史弹幕依然保留当时的身份显示）。
        //    先落库成功再广播，确保所有端看到的消息都是服务端已持久化的真实消息。
        Danmaku d = new Danmaku();
        d.setRoomId(roomId);
        d.setUserId(userId);
        d.setNickname(user.getNickname());
        d.setRole(role);
        d.setContent(content);
        d.setCreatedAt(LocalDateTime.now());
        danmakuMapper.insert(d);
        return toVo(d);
    }

    /**
     * 查询历史弹幕：
     * - afterId <= 0（首次进房）：取最近 limit 条并反转为时间正序（旧在上，新在下）；
     * - afterId > 0（断线补齐）：取 id > afterId 的消息正序返回。
     */
    public List<DanmakuVo> listHistory(Long roomId, int limit, long afterId) {
        if (roomMapper.selectById(roomId) == null) {
            throw new BizException(ErrorCodes.ROOM_NOT_FOUND, "房间不存在");
        }
        int lim = Math.min(100, Math.max(1, limit));
        List<Danmaku> list;
        if (afterId <= 0) {
            // 首次进入：取最近 lim 条，再按时间正序返回
            list = new ArrayList<>(danmakuMapper.selectList(new LambdaQueryWrapper<Danmaku>()
                    .eq(Danmaku::getRoomId, roomId)
                    .orderByDesc(Danmaku::getId)
                    .last("LIMIT " + lim)));
            Collections.reverse(list);
        } else {
            // 断线补齐：取 afterId 之后的消息
            list = danmakuMapper.selectList(new LambdaQueryWrapper<Danmaku>()
                    .eq(Danmaku::getRoomId, roomId)
                    .gt(Danmaku::getId, afterId)
                    .orderByAsc(Danmaku::getId)
                    .last("LIMIT " + lim));
        }
        return list.stream().map(this::toVo).toList();
    }

    private DanmakuVo toVo(Danmaku d) {
        long ts = d.getCreatedAt() == null
                ? System.currentTimeMillis()
                : d.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        return new DanmakuVo(d.getId(), d.getRoomId(), d.getUserId(), d.getNickname(),
                d.getRole(), d.getContent(), ts);
    }
}
