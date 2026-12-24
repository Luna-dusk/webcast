package com.example.webcast.ws;

import android.os.Handler;
import android.os.Looper;

import com.example.webcast.data.api.ApiClient;
import com.example.webcast.data.model.Danmaku;
import com.example.webcast.data.model.ErrorData;
import com.example.webcast.data.model.GiftEvent;
import com.example.webcast.data.model.JoinData;
import com.example.webcast.data.model.RoomStatusData;
import com.example.webcast.data.model.ViewerCountData;
import com.example.webcast.data.model.WsMessage;
import com.google.gson.JsonObject;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;

/**
 * 弹幕 WebSocket 客户端（基于 OkHttp WebSocket）。
 * <p>
 * 职责：
 * 1) 建立到 {@code ws://.../ws/live?token=xxx&roomId=yyy} 的长连接，握手信息在 URL 参数中携带；
 * 2) 发送弹幕 JSON：{@code {"type":"danmaku","data":{"content":"..."}}}（只传文本，身份由服务端根据 token 判定）；
 * 3) 解析服务端下发的 JSON 消息（danmaku / viewer_count / room_status / gift / join / error），
 *    并通过主线程 Handler 分发给 {@link Listener} 更新界面；
 * 4) 心跳保活（每 30 秒 ping）与非主动断开时的指数退避自动重连（1s、2s、4s…最大 30s）。
 */
public class DanmakuSocketClient {

    public interface Listener {
        void onOpen();

        void onClosed();

        void onDanmaku(Danmaku danmaku);

        void onViewerCount(int count);

        void onRoomStatus(int status);

        void onGift(GiftEvent gift);

        void onJoin(String nickname);

        void onError(int code, String msg);
    }

    // 配置 30 秒 WebSocket 协议层心跳 ping，防止手机休眠或 NAT 空闲超时导致连接假死；开启连接失败自动重试
    private final OkHttpClient client = new OkHttpClient.Builder()
            .pingInterval(30, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build();
    private final String wsUrl;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private WebSocket webSocket;
    private volatile boolean connected;
    private boolean closedByUser;
    private boolean reconnectScheduled;
    private int retryCount;

    public DanmakuSocketClient(String wsUrl, Listener listener) {
        this.wsUrl = wsUrl;
        this.listener = listener;
    }

    /** 发起 WebSocket 连接（若已被用户主动 close 则不再连接）。 */
    public void connect() {
        if (closedByUser) {
            return;
        }
        reconnectScheduled = false;
        Request request = new Request.Builder().url(wsUrl).build();
        webSocket = client.newWebSocket(request, new WebSocketListener() {
            @Override
            public void onOpen(WebSocket ws, Response response) {
                // 握手成功：标记已连接并重置重试计数器（下次断线又从 1 秒开始退避）
                connected = true;
                retryCount = 0;
                main.post(listener::onOpen);
            }

            @Override
            public void onMessage(WebSocket ws, String text) {
                // 注意：OkHttp 的 onMessage 在后台子线程回调！先解析外层 JSON，
                // 再 post 到 Android 主线程执行 dispatch，确保更新 RecyclerView/TextView 不会崩溃。
                WsMessage msg;
                try {
                    msg = ApiClient.gson().fromJson(text, WsMessage.class);
                } catch (Exception e) {
                    return; // 非合法 JSON 直接忽略，不影响连接
                }
                if (msg == null || msg.type == null) {
                    return;
                }
                main.post(() -> dispatch(msg));
            }

            @Override
            public void onClosing(WebSocket ws, int code, String reason) {
                ws.close(1000, null);
            }

            @Override
            public void onClosed(WebSocket ws, int code, String reason) {
                connected = false;
                // closedByUser 用于区分「主动退出直播间关闭」与「异常断线」：只有异常断线才自动重连
                if (!closedByUser) {
                    main.post(listener::onClosed);
                    scheduleReconnect();
                }
            }

            @Override
            public void onFailure(WebSocket ws, Throwable t, Response response) {
                connected = false;
                if (!closedByUser) {
                    main.post(listener::onClosed);
                    scheduleReconnect();
                }
            }
        });
    }

    public boolean isConnected() {
        return connected;
    }

    /** 发送一条弹幕：只发送 content 字段，昵称和主播/观众身份由服务端校验后广播回来。 */
    public void sendDanmaku(String content) {
        if (webSocket == null || !connected) {
            return;
        }
        JsonObject data = new JsonObject();
        data.addProperty("content", content);
        JsonObject root = new JsonObject();
        root.addProperty("type", "danmaku");
        root.add("data", data);
        webSocket.send(root.toString());
    }

    /** 主动关闭连接（退出直播间时调用）：置 closedByUser=true 阻止自动重连，并取消尚未执行的重连任务。 */
    public void close() {
        closedByUser = true;
        connected = false;
        main.removeCallbacksAndMessages(null);
        if (webSocket != null) {
            webSocket.close(1000, "leave");
            webSocket = null;
        }
    }

    /** 指数退避重连：延迟依次为 1s、2s、4s、8s、16s、32s 封顶到 30s，避免网络故障时疯狂重连刷爆服务器。 */
    private void scheduleReconnect() {
        if (closedByUser || reconnectScheduled) {
            return;
        }
        reconnectScheduled = true;
        long delay = Math.min(30_000L, 1000L << Math.min(retryCount++, 5));
        main.postDelayed(this::connect, delay);
    }

    /** 按消息 type 把 data 节点反序列化成对应的数据模型，回调给界面层（运行在主线程）。 */
    private void dispatch(WsMessage msg) {
        try {
            switch (msg.type) {
                case "danmaku": {
                    Danmaku d = ApiClient.gson().fromJson(msg.data, Danmaku.class);
                    if (d != null) {
                        listener.onDanmaku(d);
                    }
                    break;
                }
                case "viewer_count": {
                    ViewerCountData d = ApiClient.gson().fromJson(msg.data, ViewerCountData.class);
                    if (d != null) {
                        listener.onViewerCount(d.count);
                    }
                    break;
                }
                case "room_status": {
                    RoomStatusData d = ApiClient.gson().fromJson(msg.data, RoomStatusData.class);
                    if (d != null) {
                        listener.onRoomStatus(d.status);
                    }
                    break;
                }
                case "gift": {
                    GiftEvent d = ApiClient.gson().fromJson(msg.data, GiftEvent.class);
                    if (d != null) {
                        listener.onGift(d);
                    }
                    break;
                }
                case "join": {
                    JoinData d = ApiClient.gson().fromJson(msg.data, JoinData.class);
                    if (d != null && d.nickname != null) {
                        listener.onJoin(d.nickname);
                    }
                    break;
                }
                case "error": {
                    ErrorData d = ApiClient.gson().fromJson(msg.data, ErrorData.class);
                    if (d != null) {
                        listener.onError(d.code, d.msg);
                    }
                    break;
                }
                default:
                    break;
            }
        } catch (Exception ignored) {
            // ignore malformed message
        }
    }
}
