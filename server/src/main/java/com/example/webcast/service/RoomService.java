package com.example.webcast.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.webcast.common.BizException;
import com.example.webcast.common.ErrorCodes;
import com.example.webcast.config.AppProperties;
import com.example.webcast.dto.CreateRoomReq;
import com.example.webcast.dto.CreateRoomResp;
import com.example.webcast.dto.PageResp;
import com.example.webcast.dto.RoomDetailVo;
import com.example.webcast.dto.RoomItemVo;
import com.example.webcast.entity.Room;
import com.example.webcast.entity.User;
import com.example.webcast.mapper.RoomMapper;
import com.example.webcast.mapper.UserMapper;
import com.example.webcast.ws.LiveWsHandler;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 直播间核心服务：负责房间创建、列表查询、详情查询、结束直播，以及 SRS 推流回调状态机处理。
 * <p>
 * 房间状态机（t_room.status）：
 * <pre>
 *   0 (STATUS_CREATED 已创建未开播)
 *      │  主播推流 → SRS on_publish 回调校验 pushToken 通过
 *      ▼
 *   1 (STATUS_LIVE 直播中，出现在列表页)
 *      │  主动 /end 结束，或断流超过 10 秒宽限期 (on_unpublish 触发定时器)，或定时对账发现 SRS 已无此流
 *      ▼
 *   2 (STATUS_ENDED 已结束，从列表消失，WebSocket 广播通知所有观众)
 * </pre>
 */
@Service
public class RoomService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final RoomMapper roomMapper;
    private final UserMapper userMapper;
    private final AppProperties props;
    private final LiveWsHandler liveWsHandler;
    private final FollowService followService;
    private final ScheduledExecutorService graceScheduler;
    private final Map<Long, ScheduledFuture<?>> graceTimers = new ConcurrentHashMap<>();

    public RoomService(RoomMapper roomMapper, UserMapper userMapper,
                       AppProperties props, LiveWsHandler liveWsHandler,
                       FollowService followService) {
        this.roomMapper = roomMapper;
        this.userMapper = userMapper;
        this.props = props;
        this.liveWsHandler = liveWsHandler;
        this.followService = followService;
        this.graceScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "unpublish-grace");
            t.setDaemon(true);
            return t;
        });
    }

    @PreDestroy
    public void shutdown() {
        graceScheduler.shutdownNow();
    }

    /**
     * 创建直播间（只有主播角色 role=1 可调用）。
     *
     * @param userId 当前登录用户 ID（来自拦截器解析 JWT 后的 UserContext，不可由前端伪造）
     * @param req    创建请求（标题等）
     * @return 房间 ID、流名、带鉴权 token 的 RTMP 推流地址、HTTP-FLV 和 HLS 拉流地址
     */
    @Transactional
    public CreateRoomResp createRoom(Long userId, CreateRoomReq req) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ErrorCodes.USER_NOT_FOUND, "用户不存在");
        }
        // 后端强制角色校验：即使前端伪造请求，非主播账号也无法创建直播间
        if (user.getRole() == null || user.getRole() != 1) {
            throw new BizException(ErrorCodes.FORBIDDEN, "只有主播账号可以开播");
        }
        Room room = new Room();
        room.setAnchorId(userId); // 绑定房主 userId，后续判断「谁在房间里是主播」以此为依据
        room.setTitle(req.title().trim());
        if (req.coverUrl() != null) {
            room.setCoverUrl(req.coverUrl().trim()); // 不传封面时留 null，用数据库 DEFAULT ''
        }
        // 先插入临时唯一 stream_name（因为数据库 uk_stream_name 有唯一索引，而自增 id 要 insert 后才知道），
        // 拿到自增 id 后再更新成正式的 room_{id}，保证流名简洁且与房间一一对应。
        room.setStreamName("tmp_" + UUID.randomUUID().toString().replace("-", "").substring(0, 24));
        room.setPushToken(randomToken()); // 生成 32 位随机十六进制推流令牌（与登录 JWT 独立）
        // status（默认 0 未开播）、viewer_count（默认 0）、created_at（默认当前时间）均交给数据库 DEFAULT
        roomMapper.insert(room); // 执行后 room.id 被自动填充为自增主键（即直播间 ID）

        // 用真实房间 ID 生成正式流名 room_{roomId}
        String streamName = "room_" + room.getId();
        room.setStreamName(streamName);
        roomMapper.updateById(room);

        // 返回推拉流完整地址；MEDIA_HOST 为服务器局域网/公网 IP，客户端直接拿着去推流或拉流
        return new CreateRoomResp(
                room.getId(),
                streamName,
                buildPushUrl(streamName, room.getPushToken()),
                buildFlvUrl(streamName),
                buildHlsUrl(streamName)
        );
    }

    /**
     * 分页查询直播间列表：只返回 status = 1（直播中）的房间，支持按「我关注的主播」过滤。
     * 查询结果附带每个房间的封面/预览地址（flvUrl、hlsUrl），供首页卡片实时预览使用。
     */
    public PageResp<RoomItemVo> listLiveRooms(int page, int size, boolean followingOnly, Long userId) {
        int p = Math.max(1, page);
        int s = Math.min(50, Math.max(1, size)); // 限制单页最大 50 条，防止恶意超大分页
        List<Long> followedIds = null;
        if (followingOnly) {
            followedIds = userId == null ? List.of() : followService.followingIds(userId);
            if (followedIds.isEmpty()) {
                // 关注列表为空直接短路返回，避免拼出 SQL "IN ()" 语法错误
                return new PageResp<>(List.of(), 0, p, s);
            }
        }
        // 核心过滤条件：只查 status = STATUS_LIVE（正在直播中）的房间
        LambdaQueryWrapper<Room> countQw = new LambdaQueryWrapper<Room>().eq(Room::getStatus, Room.STATUS_LIVE);
        LambdaQueryWrapper<Room> listQw = new LambdaQueryWrapper<Room>().eq(Room::getStatus, Room.STATUS_LIVE);
        if (followedIds != null) {
            countQw.in(Room::getAnchorId, followedIds);
            listQw.in(Room::getAnchorId, followedIds);
        }
        long total = roomMapper.selectCount(countQw);
        long offset = (long) (p - 1) * s;
        List<Room> rooms = roomMapper.selectList(listQw
                .orderByDesc(Room::getStartedAt)
                .orderByDesc(Room::getId)
                .last("LIMIT " + s + " OFFSET " + offset));
        if (rooms.isEmpty()) {
            return new PageResp<>(List.of(), total, p, s);
        }
        // 批量查询本页涉及的所有主播用户信息（一次 IN 查询，避免在循环里逐个查库的 N+1 问题）
        Set<Long> anchorIds = rooms.stream().map(Room::getAnchorId).collect(Collectors.toSet());
        Map<Long, User> anchors = userMapper.selectBatchIds(anchorIds).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        List<RoomItemVo> list = rooms.stream().map(r -> {
            User a = anchors.get(r.getAnchorId());
            return new RoomItemVo(
                    r.getId(), r.getTitle(), r.getCoverUrl(), r.getAnchorId(),
                    a == null ? "主播" : a.getNickname(),
                    a == null ? "" : a.getAvatarUrl(),
                    r.getViewerCount(), r.getStatus(),
                    buildHlsUrl(r.getStreamName()), buildFlvUrl(r.getStreamName()));
        }).toList();
        return new PageResp<>(list, total, p, s);
    }

    /** 查询房间详情：观众点击进入直播间时调用，同时返回最新状态、拉流地址和是否已关注主播。 */
    public RoomDetailVo getRoomDetail(Long roomId, Long userId) {
        Room room = roomMapper.selectById(roomId);
        if (room == null) {
            throw new BizException(ErrorCodes.ROOM_NOT_FOUND, "房间不存在"); // 对应业务码 40402
        }
        User a = userMapper.selectById(room.getAnchorId());
        boolean followed = userId != null && followService.isFollowing(userId, room.getAnchorId());
        long followerCount = followService.countFollowers(room.getAnchorId());
        return new RoomDetailVo(
                room.getId(), room.getTitle(), room.getCoverUrl(), room.getAnchorId(),
                a == null ? "主播" : a.getNickname(),
                a == null ? "" : a.getAvatarUrl(),
                room.getViewerCount(), room.getStatus(), room.getStreamName(),
                buildHlsUrl(room.getStreamName()), buildFlvUrl(room.getStreamName()),
                followed, followerCount);
    }

    /**
     * 主动结束直播：只有本房间的房主（anchorId）本人有权限调用。
     */
    public void endRoom(Long roomId, Long userId) {
        Room room = roomMapper.selectById(roomId);
        if (room == null) {
            throw new BizException(ErrorCodes.ROOM_NOT_FOUND, "房间不存在");
        }
        // 房主身份校验：观众或其他人不能关掉别人的直播间
        if (!room.getAnchorId().equals(userId)) {
            throw new BizException(ErrorCodes.FORBIDDEN, "只有房主可以结束直播");
        }
        cancelGrace(roomId); // 取消可能存在的断流宽限定时器
        if (room.getStatus() != null && room.getStatus() == Room.STATUS_ENDED) {
            return;
        }
        int rows = roomMapper.update(null, new LambdaUpdateWrapper<Room>()
                .eq(Room::getId, roomId)
                .in(Room::getStatus, Room.STATUS_CREATED, Room.STATUS_LIVE)
                .set(Room::getStatus, Room.STATUS_ENDED)
                .set(Room::getEndedAt, LocalDateTime.now())
                .set(Room::getViewerCount, 0));
        if (rows > 0) {
            // 状态确实从「直播中/已创建」变为「已结束」时，通过 WebSocket 通知房间内所有人弹出「直播已结束」
            liveWsHandler.broadcastRoomStatus(roomId, Room.STATUS_ENDED);
        }
    }

    /**
     * SRS on_publish 回调处理：决定本次推流是否放行。
     * 只有房间存在、推流 URL 上的 token 与数据库 pushToken 完全一致且房间未结束时才返回 true。
     */
    public boolean onPublish(Long roomId, String token) {
        Room room = roomMapper.selectById(roomId);
        // 推流令牌校验：推流地址里的 ?token=xxx 必须等于建房间时分配的 pushToken
        if (room == null || token == null || !token.equals(room.getPushToken())) {
            return false;
        }
        if (room.getStatus() != null && room.getStatus() == Room.STATUS_ENDED) {
            return false; // 已结束的直播间不允许重新推流复活
        }
        cancelGrace(roomId); // 如果是断流重连且在宽限期内，取消关闭倒计时
        LocalDateTime now = LocalDateTime.now();
        int rows = roomMapper.update(null, new LambdaUpdateWrapper<Room>()
                .eq(Room::getId, roomId)
                .in(Room::getStatus, Room.STATUS_CREATED, Room.STATUS_LIVE)
                .set(Room::getStatus, Room.STATUS_LIVE)
                .set(Room::getStartedAt, room.getStartedAt() == null ? now : room.getStartedAt()));
        if (rows > 0) {
            // 成功进入直播中状态：广播给房间成员（含提前进入的观众端），房间开始出现在首页列表
            liveWsHandler.broadcastRoomStatus(roomId, Room.STATUS_LIVE);
        }
        return true;
    }

    /**
     * SRS on_unpublish 回调（推流断开）：不立即结束房间，而是给一个宽限期（默认 10 秒）。
     * 防止主播网络瞬间抖动、Wi-Fi 切 4G 导致闪断就把直播间关掉；宽限期内重连则取消定时器。
     */
    public void onUnpublish(Long roomId) {
        Room room = roomMapper.selectById(roomId);
        if (room == null || room.getStatus() == null || room.getStatus() != Room.STATUS_LIVE) {
            return;
        }
        cancelGrace(roomId);
        ScheduledFuture<?> future = graceScheduler.schedule(
                () -> finishRoomIfLive(roomId),
                Math.max(0, props.getUnpublishGraceSeconds()),
                TimeUnit.SECONDS);
        graceTimers.put(roomId, future);
    }

    /** 宽限期到点后的真正关闭动作：用「status 仍为 LIVE」作为条件做原子更新，避免重复结束。 */
    private void finishRoomIfLive(Long roomId) {
        graceTimers.remove(roomId);
        int rows = roomMapper.update(null, new LambdaUpdateWrapper<Room>()
                .eq(Room::getId, roomId)
                .eq(Room::getStatus, Room.STATUS_LIVE)
                .set(Room::getStatus, Room.STATUS_ENDED)
                .set(Room::getEndedAt, LocalDateTime.now())
                .set(Room::getViewerCount, 0));
        if (rows > 0) {
            liveWsHandler.broadcastRoomStatus(roomId, Room.STATUS_ENDED);
        }
    }

    private void cancelGrace(Long roomId) {
        ScheduledFuture<?> future = graceTimers.remove(roomId);
        if (future != null) {
            future.cancel(false);
        }
    }

    /** 定时任务调用：关闭创建后超过指定分钟数（默认 30 分钟）仍未开播的空房间。 */
    public void closeStaleCreatedRooms() {
        LocalDateTime cutoff = LocalDateTime.now().minusMinutes(props.getRoomCreateTimeoutMinutes());
        List<Room> stale = roomMapper.selectList(new LambdaQueryWrapper<Room>()
                .eq(Room::getStatus, Room.STATUS_CREATED)
                .lt(Room::getCreatedAt, cutoff));
        for (Room r : stale) {
            closeIfStatus(r.getId(), Room.STATUS_CREATED);
        }
    }

    /** 定时对账：数据库显示 LIVE 但 SRS 实际已无该流（如进程异常退出漏掉回调）时关闭房间。 */
    public void closeOfflineLiveRooms(Set<String> activeStreamNames) {
        List<Room> lives = roomMapper.selectList(new LambdaQueryWrapper<Room>()
                .eq(Room::getStatus, Room.STATUS_LIVE));
        LocalDateTime now = LocalDateTime.now();
        for (Room r : lives) {
            if (r.getStartedAt() != null && r.getStartedAt().isAfter(now.minusSeconds(30))) {
                continue; // 刚开播，给回调/推流一点时间
            }
            if (!activeStreamNames.contains(r.getStreamName())) {
                closeIfStatus(r.getId(), Room.STATUS_LIVE);
            }
        }
    }

    private void closeIfStatus(Long roomId, int expectedStatus) {
        int rows = roomMapper.update(null, new LambdaUpdateWrapper<Room>()
                .eq(Room::getId, roomId)
                .eq(Room::getStatus, expectedStatus)
                .set(Room::getStatus, Room.STATUS_ENDED)
                .set(Room::getEndedAt, LocalDateTime.now())
                .set(Room::getViewerCount, 0));
        if (rows > 0) {
            liveWsHandler.broadcastRoomStatus(roomId, Room.STATUS_ENDED);
        }
    }

    // ---- 媒体地址拼装：统一使用配置的 MEDIA_HOST（手机/观众能访问到的服务器局域网或公网 IP） ----

    /** 生成 RTMP 推流地址：rtmp://{mediaHost}:1935/live/{streamName}?token={token} */
    public String buildPushUrl(String streamName, String token) {
        return "rtmp://" + props.getMediaHost() + ":" + props.getSrsRtmpPort()
                + "/live/" + streamName + "?token=" + token;
    }

    /** 生成 HTTP-FLV 低延迟拉流地址：http://{mediaHost}:8080/live/{streamName}.flv */
    public String buildFlvUrl(String streamName) {
        return "http://" + props.getMediaHost() + ":" + props.getSrsHttpPort()
                + "/live/" + streamName + ".flv";
    }

    /** 生成 HLS 拉流地址：http://{mediaHost}:8080/live/{streamName}.m3u8 */
    public String buildHlsUrl(String streamName) {
        return "http://" + props.getMediaHost() + ":" + props.getSrsHttpPort()
                + "/live/" + streamName + ".m3u8";
    }

    /** 用密码学安全的随机数生成器 SecureRandom 生成 16 字节（32 位十六进制）随机推流 token。 */
    private static String randomToken() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        StringBuilder sb = new StringBuilder(32);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
