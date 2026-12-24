package com.example.webcast.controller;

import com.example.webcast.common.ApiResponse;
import com.example.webcast.common.UserContext;
import com.example.webcast.dto.CreateRoomReq;
import com.example.webcast.dto.CreateRoomResp;
import com.example.webcast.dto.DanmakuVo;
import com.example.webcast.dto.PageResp;
import com.example.webcast.dto.RoomDetailVo;
import com.example.webcast.dto.RoomItemVo;
import com.example.webcast.dto.SendDanmakuReq;
import com.example.webcast.service.DanmakuService;
import com.example.webcast.service.RoomService;
import com.example.webcast.ws.LiveWsHandler;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 直播间 REST 接口控制器。
 * 所有接口均需携带 JWT（AuthInterceptor 已拦截 /api/**），用户 ID 从 UserContext.get() 获取。
 */
@RestController
@RequestMapping("/api/rooms")
public class RoomController {

    private final RoomService roomService;
    private final DanmakuService danmakuService;
    private final LiveWsHandler liveWsHandler;

    public RoomController(RoomService roomService, DanmakuService danmakuService, LiveWsHandler liveWsHandler) {
        this.roomService = roomService;
        this.danmakuService = danmakuService;
        this.liveWsHandler = liveWsHandler;
    }

    /** 获取正在直播的直播间列表（RecyclerView 数据源），支持关注过滤和分页。 */
    @GetMapping
    public ApiResponse<PageResp<RoomItemVo>> list(
            @RequestParam(defaultValue = "live") String status,
            @RequestParam(defaultValue = "false") boolean following,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(roomService.listLiveRooms(page, size, following, UserContext.get()));
    }

    /** 创建直播间（仅 role=1 主播可调），返回房间 ID 和带 token 的推流地址。 */
    @PostMapping
    public ApiResponse<CreateRoomResp> create(@Valid @RequestBody CreateRoomReq req) {
        return ApiResponse.ok(roomService.createRoom(UserContext.get(), req));
    }

    /** 获取指定房间详情（观众点进直播间时拉取最新拉流地址与直播状态）。 */
    @GetMapping("/{id}")
    public ApiResponse<RoomDetailVo> detail(@PathVariable Long id) {
        return ApiResponse.ok(roomService.getRoomDetail(id, UserContext.get()));
    }

    /** 结束直播（仅房主本人可调用），结束后房间状态改为 2 并 WebSocket 广播。 */
    @PostMapping("/{id}/end")
    public ApiResponse<Void> end(@PathVariable Long id) {
        roomService.endRoom(id, UserContext.get());
        return ApiResponse.ok();
    }

    /** 分页获取历史弹幕：进入直播间首屏加载最近 50 条，或按 afterId 断线补齐。 */
    @GetMapping("/{id}/danmaku")
    public ApiResponse<List<DanmakuVo>> history(
            @PathVariable Long id,
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") long afterId) {
        return ApiResponse.ok(danmakuService.listHistory(id, limit, afterId));
    }

    /** REST fallback for sending danmaku when WebSocket is unavailable. */
    @PostMapping("/{id}/danmaku")
    public ApiResponse<DanmakuVo> send(@PathVariable Long id, @Valid @RequestBody SendDanmakuReq req) {
        DanmakuVo vo = danmakuService.send(id, UserContext.get(), req.content());
        liveWsHandler.broadcastDanmaku(vo);
        return ApiResponse.ok(vo);
    }
}
