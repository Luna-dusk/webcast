package com.example.webcast.ui.live;

import android.Manifest;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.WindowManager;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.example.webcast.BuildConfig;
import com.example.webcast.R;
import com.example.webcast.data.api.ApiCallback;
import com.example.webcast.data.local.TokenStore;
import com.example.webcast.data.model.CreateRoomResp;
import com.example.webcast.data.model.Danmaku;
import com.example.webcast.data.model.GiftEvent;
import com.example.webcast.data.model.RoomDetail;
import com.example.webcast.data.model.User;
import com.example.webcast.data.repo.RoomRepository;
import com.example.webcast.databinding.ActivityGoLiveBinding;
import com.example.webcast.media.HostCameraAgent;
import com.example.webcast.media.PlayerManager;
import com.example.webcast.media.PusherManager;
import com.example.webcast.ui.watch.ChatAdapter;
import com.example.webcast.ui.watch.ChatItem;
import com.example.webcast.util.UiUtil;
import com.example.webcast.ws.DanmakuSocketClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 主播开播页（推流端核心实现）。
 * <p>
 * 两种运行模式：
 * <ul>
 *   <li>真机模式（hostPushMode=false）：App 内 RootEncoder 直接采集手机摄像头/麦克风编码推 RTMP；</li>
 *   <li>电脑演示模式（hostPushMode=true，运行在模拟器上自动开启）：模拟器透传 USB 摄像头帧率过低，
 *       因此点击开始推流后请求宿主机推流助手（host_pusher_agent.py）用电脑 ffmpeg 直推摄像头，
 *       主播页用 ExoPlayer 拉自己的直播流做画面回显（主播看到的就是观众看到的画面）。</li>
 * </ul>
 * 两种模式在推流成功后都会进入「我的直播间」界面：叠加主播信息/观看人数/实时弹幕区/礼物横幅/弹幕输入栏，
 * 并复用同一套 WebSocket 与 ChatAdapter；结束直播时释放资源并调用 POST /api/rooms/{id}/end。
 */
public class GoLiveActivity extends AppCompatActivity
        implements PusherManager.Callback, DanmakuSocketClient.Listener {

    private ActivityGoLiveBinding binding;
    private PusherManager pusherManager;
    private PlayerManager playerManager;
    private final HostCameraAgent hostAgent = new HostCameraAgent();
    private DanmakuSocketClient socketClient;
    private ChatAdapter chatAdapter;
    private final RoomRepository roomRepository = new RoomRepository();
    private final Handler main = new Handler(Looper.getMainLooper());

    /** 模拟器开播：用宿主机摄像头直接推流，App 拉流回显（画面即观众看到的画面）。 */
    private boolean hostPushMode;
    private boolean hostPushing;

    private CreateRoomResp room;
    private boolean surfaceReady;
    private boolean prepared;
    private boolean ending;
    private boolean liveMode;

    private final Runnable hideGiftBanner = () -> {
        if (binding != null) {
            binding.tvGiftBanner.setVisibility(View.GONE);
        }
    };

    /**
     * 动态权限申请器（同时申请相机 + 麦克风权限）：
     * 两者均授权 -> 初始化编码器并开启本地预览；
     * 任一拒绝 -> 状态栏提示权限不足，并把按钮改为「重试」允许用户重新授权（不崩溃、不死锁）。
     */
    private final ActivityResultLauncher<String[]> permissionLauncher =
            registerForActivityResult(new ActivityResultContracts.RequestMultiplePermissions(), result -> {
                boolean cam = Boolean.TRUE.equals(result.get(Manifest.permission.CAMERA));
                boolean mic = Boolean.TRUE.equals(result.get(Manifest.permission.RECORD_AUDIO));
                if (cam && mic) {
                    preparePreview();
                } else {
                    binding.tvStatus.setText(R.string.permission_needed);
                    UiUtil.toast(this, getString(R.string.permission_needed));
                    binding.btnCreateRoom.setEnabled(true);
                    binding.btnCreateRoom.setAlpha(1f);
                    binding.btnCreateRoom.setText(R.string.btn_retry);
                }
            });

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        hostPushMode = HostCameraAgent.isEmulator();
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        binding = ActivityGoLiveBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());

        binding.recyclerChat.setLayoutManager(new LinearLayoutManager(this));
        chatAdapter = new ChatAdapter(binding.recyclerChat);
        binding.recyclerChat.setAdapter(chatAdapter);
        binding.btnSend.setOnClickListener(v -> sendDanmaku());

        if (hostPushMode) {
            // 电脑摄像头推流模式：不占用模拟器摄像头，预览区由播放自己的直播流显示
            binding.surfacePreview.setVisibility(View.GONE);
        } else {
            setupLocalCameraPreview();
        }

        binding.btnStartStop.setAlpha(0.4f);
        binding.btnCreateRoom.setOnClickListener(v -> createRoom());
        binding.btnStartStop.setOnClickListener(v -> onStartStopClicked());
    }

    /** 真机模式：绑定 SurfaceView 生命周期（Surface 就绪后开启预览，Surface 销毁时停止预览与推流）。 */
    private void setupLocalCameraPreview() {
        pusherManager = new PusherManager(this, binding.surfacePreview, this);
        binding.surfacePreview.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(@NonNull SurfaceHolder holder) {
                surfaceReady = true;
                if (prepared && pusherManager != null) {
                    try {
                        pusherManager.startPreview();
                    } catch (Exception ignored) {
                    }
                }
            }

            @Override
            public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {
                // no-op
            }

            @Override
            public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
                surfaceReady = false;
                if (pusherManager != null) {
                    try {
                        pusherManager.stopStream();
                        pusherManager.stopPreview();
                    } catch (Exception ignored) {
                    }
                }
            }
        });
    }

    /**
     * 第一步：点击「创建直播间」-> POST /api/rooms 请求后端分配 roomId 和带 token 的推流地址。
     * 按钮有明确的「创建直播间 -> 创建中… -> 直播间已创建 ✓」文字与置灰状态反馈。
     */
    private void createRoom() {
        if (room != null) {
            if (!hostPushMode) {
                requestPermissionsIfNeeded();
            }
            return;
        }
        String title = binding.etTitle.getText().toString().trim();
        if (TextUtils.isEmpty(title)) {
            UiUtil.toast(this, getString(R.string.toast_need_title));
            return;
        }
        binding.btnCreateRoom.setEnabled(false);
        binding.btnCreateRoom.setAlpha(0.6f);
        binding.btnCreateRoom.setText(R.string.btn_creating_room);
        roomRepository.createRoom(title, new ApiCallback<CreateRoomResp>() {
            @Override
            public void onSuccess(CreateRoomResp data) {
                if (binding == null) {
                    return;
                }
                room = data;
                binding.etTitle.setEnabled(false);
                binding.etTitle.setAlpha(0.6f);
                binding.btnCreateRoom.setEnabled(false);
                binding.btnCreateRoom.setAlpha(0.45f);
                binding.btnCreateRoom.setText(R.string.btn_room_created);
                if (hostPushMode) {
                    binding.btnStartStop.setEnabled(true);
                    binding.btnStartStop.setAlpha(1f);
                    binding.btnStartStop.setText(R.string.btn_start_push);
                    binding.tvStatus.setText("直播间已创建，点击「开始推流」用电脑摄像头开播");
                    UiUtil.toast(GoLiveActivity.this, "直播间已创建，点击「开始推流」开播");
                } else {
                    binding.tvStatus.setText(R.string.state_idle);
                    UiUtil.toast(GoLiveActivity.this, getString(hasCameraAndMic()
                            ? R.string.toast_room_created_ready : R.string.toast_room_created));
                    requestPermissionsIfNeeded();
                }
            }

            @Override
            public void onError(int code, String msg) {
                if (binding == null) {
                    return;
                }
                binding.btnCreateRoom.setEnabled(true);
                binding.btnCreateRoom.setAlpha(1f);
                binding.btnCreateRoom.setText(R.string.btn_create_room);
                UiUtil.toast(GoLiveActivity.this, msg);
            }
        });
    }

    private void requestPermissionsIfNeeded() {
        if (hasCameraAndMic()) {
            preparePreview();
            return;
        }
        permissionLauncher.launch(new String[]{
                Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO
        });
    }

    private boolean hasCameraAndMic() {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                && ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    /** 权限就绪后初始化音视频编码参数并开启摄像头预览，状态更新为「预览中，点击下方「开始推流」」。 */
    private void preparePreview() {
        if (prepared || pusherManager == null) {
            return;
        }
        boolean ok;
        try {
            ok = pusherManager.prepare();
        } catch (Exception e) {
            ok = false;
        }
        if (!ok) {
            binding.tvStatus.setText(R.string.state_failed);
            UiUtil.toast(this, "音视频参数初始化失败，请检查权限或设备");
            return;
        }
        prepared = true;
        binding.btnStartStop.setEnabled(true);
        binding.btnStartStop.setAlpha(1f);
        binding.tvStatus.setText(R.string.state_previewing);
        if (surfaceReady) {
            try {
                pusherManager.startPreview();
            } catch (Exception ignored) {
            }
        }
    }

    /** 点击底部主按钮（未推流时=开始推流，推流中=结束直播弹确认框）。 */
    private void onStartStopClicked() {
        if (room == null) {
            return;
        }
        if (hostPushMode) {
            if (!hostPushing) {
                binding.btnStartStop.setEnabled(false);
                binding.btnStartStop.setAlpha(0.5f);
                binding.tvStatus.setText("正在启动电脑摄像头推流…");
                hostAgent.start(room.pushUrl, new HostCameraAgent.Callback() {
                    @Override
                    public void onSuccess() {
                        if (binding == null || ending) {
                            return;
                        }
                        hostPushing = true;
                        binding.tvStatus.setText("推流中（电脑摄像头）");
                        binding.btnStartStop.setEnabled(true);
                        binding.btnStartStop.setAlpha(1f);
                        binding.btnStartStop.setText(R.string.btn_end_push);
                        enterLiveMode();
                        startSelfPlayback();
                    }

                    @Override
                    public void onError(String message) {
                        if (binding == null) {
                            return;
                        }
                        binding.tvStatus.setText(message);
                        binding.btnStartStop.setEnabled(true);
                        binding.btnStartStop.setAlpha(1f);
                        binding.btnStartStop.setText(R.string.btn_start_push);
                        UiUtil.toast(GoLiveActivity.this, message);
                    }
                });
            } else {
                confirmEnd();
            }
            return;
        }

        if (!prepared || pusherManager == null) {
            return;
        }
        if (!pusherManager.isStreaming()) {
            binding.btnStartStop.setEnabled(false);
            binding.btnStartStop.setAlpha(0.5f);
            binding.tvStatus.setText(R.string.state_connecting);
            pusherManager.startStream(room.pushUrl);
        } else {
            confirmEnd();
        }
    }

    private void startSelfPlayback() {
        if (!hostPushMode || binding == null || room == null) {
            return;
        }
        binding.surfacePreview.setVisibility(View.GONE);
        binding.playerView.setVisibility(View.VISIBLE);
        String playUrl = PlayerManager.choosePlayUrl(room.flvUrl, room.hlsUrl);
        if (TextUtils.isEmpty(playUrl)) {
            return;
        }
        if (playerManager == null) {
            playerManager = new PlayerManager(this, binding.playerView, selfPlayListener);
        }
        playerManager.play(playUrl);
    }

    private final Player.Listener selfPlayListener = new Player.Listener() {
        @Override
        public void onPlaybackStateChanged(int state) {
            if (state == Player.STATE_READY && binding != null && !ending) {
                binding.tvStatus.setText("推流中 · 画面回显（与观众一致）");
            }
        }

        @Override
        public void onPlayerError(PlaybackException error) {
            // FLV 刚起流时可能尚未出关键帧，稍后重试一次
            if (!ending && hostPushing) {
                main.postDelayed(() -> {
                    if (!ending && hostPushing && playerManager != null && room != null) {
                        playerManager.play(PlayerManager.choosePlayUrl(room.flvUrl, room.hlsUrl));
                    }
                }, 1500);
            }
        }
    };

    // ---- 直播中：主播端自己的直播间页面（画面 + 主播信息 + 弹幕 + 观看人数） ----

    /**
     * 推流成功后切换到「我的直播间」主播视角：
     * 隐藏标题输入区，显示「● 直播中」徽标、主播头像/昵称/粉丝/观看人数栏、弹幕聊天区、礼物横幅和底部弹幕输入框。
     */
    private void enterLiveMode() {
        if (liveMode) {
            return;
        }
        liveMode = true;
        binding.setupPanel.setVisibility(View.GONE);
        binding.tvPageTitle.setText(R.string.title_my_room);
        binding.tvLiveBadge.setVisibility(View.VISIBLE);
        binding.liveHeader.setVisibility(View.VISIBLE);
        binding.recyclerChat.setVisibility(View.VISIBLE);
        binding.chatInputBar.setVisibility(View.VISIBLE);
        binding.tvAnchorSub.setText(getString(R.string.fans_fmt, 0));
        binding.tvViewerCount.setText(getString(R.string.viewers_fmt, 0));

        User cached = TokenStore.getUser();
        if (cached != null) {
            binding.tvAnchorName.setText(cached.nickname);
            loadAvatar(cached.avatarUrl);
        }
        loadLiveInfo();
        loadHistory();
        startSocket();
    }

    private void loadAvatar(String url) {
        Glide.with(this)
                .load(url)
                .placeholder(R.drawable.ic_avatar_default)
                .error(R.drawable.ic_avatar_default)
                .circleCrop()
                .into(binding.ivAnchorAvatar);
    }

    private void loadLiveInfo() {
        if (room == null) {
            return;
        }
        roomRepository.roomDetail(room.roomId, new ApiCallback<RoomDetail>() {
            @Override
            public void onSuccess(RoomDetail data) {
                if (binding == null) {
                    return;
                }
                binding.tvAnchorName.setText(data.anchorNickname);
                binding.tvAnchorSub.setText(getString(R.string.fans_fmt, data.anchorFollowerCount));
                binding.tvViewerCount.setText(getString(R.string.viewers_fmt, data.viewerCount));
                loadAvatar(data.anchorAvatar);
            }

            @Override
            public void onError(int code, String msg) {
                // 观看人数由 WebSocket 推送更新
            }
        });
    }

    private void loadHistory() {
        if (room == null) {
            return;
        }
        roomRepository.danmakuHistory(room.roomId, 50, 0, new ApiCallback<List<Danmaku>>() {
            @Override
            public void onSuccess(List<Danmaku> data) {
                List<ChatItem> items = new ArrayList<>();
                if (data != null) {
                    for (Danmaku d : data) {
                        items.add(ChatItem.danmaku(d));
                    }
                }
                if (chatAdapter != null) {
                    chatAdapter.setAll(items);
                }
            }

            @Override
            public void onError(int code, String msg) {
                // 历史消息可选，实时消息走 WebSocket
            }
        });
    }

    private void startSocket() {
        if (socketClient != null || room == null) {
            return;
        }
        String token = TokenStore.getToken();
        if (token == null) {
            return;
        }
        String base = BuildConfig.WS_BASE_URL;
        if (!base.endsWith("/")) {
            base = base + "/";
        }
        String encoded = URLEncoder.encode(token, StandardCharsets.UTF_8);
        String url = base + "ws/live?token=" + encoded + "&roomId=" + room.roomId;
        socketClient = new DanmakuSocketClient(url, this);
        socketClient.connect();
    }

    private void stopSocket() {
        if (socketClient != null) {
            socketClient.close();
            socketClient = null;
        }
    }

    private void sendDanmaku() {
        if (binding == null) {
            return;
        }
        String content = binding.etDanmaku.getText().toString().trim();
        if (TextUtils.isEmpty(content)) {
            UiUtil.toast(this, getString(R.string.toast_danmaku_empty));
            return;
        }
        if (socketClient == null || !socketClient.isConnected()) {
            UiUtil.toast(this, getString(R.string.toast_ws_not_connected));
            return;
        }
        socketClient.sendDanmaku(content);
        binding.etDanmaku.setText("");
    }

    private void showGiftBanner(GiftEvent gift) {
        if (binding == null) {
            return;
        }
        String text = "🎁 " + (gift.nickname == null ? "" : gift.nickname)
                + " 送出 " + (gift.giftName == null ? "" : gift.giftName)
                + " " + (gift.giftIcon == null ? "" : gift.giftIcon)
                + " ×" + gift.count;
        binding.tvGiftBanner.setText(text);
        binding.tvGiftBanner.setVisibility(View.VISIBLE);
        main.removeCallbacks(hideGiftBanner);
        main.postDelayed(hideGiftBanner, 2500);
    }

    private void confirmEnd() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.dialog_end_title)
                .setMessage(R.string.dialog_end_msg)
                .setPositiveButton(R.string.btn_confirm, (d, w) -> endLive())
                .setNegativeButton(R.string.btn_cancel, null)
                .show();
    }

    /**
     * 结束直播核心清理流程：
     * 1) 停止弹幕 WebSocket 和本地拉流回显；
     * 2) 停止推流（真机停 RootEncoder，模拟器模式通知电脑助手停 ffmpeg）与本地预览，释放摄像头/麦克风；
     * 3) 调用后端 POST /api/rooms/{id}/end 把房间置为已结束（服务端同时 WebSocket 广播下播给所有观众）；
     * 4) 关闭当前页面返回首页。
     */
    private void endLive() {
        if (ending) {
            return;
        }
        ending = true;
        main.removeCallbacks(hideGiftBanner);
        stopSocket();
        stopPlayback();
        if (hostPushMode) {
            hostPushing = false;
            hostAgent.stop();
        }
        if (pusherManager != null) {
            try {
                pusherManager.stopStream();
                pusherManager.stopPreview();
            } catch (Exception ignored) {
            }
        }
        if (room != null) {
            roomRepository.endRoom(room.roomId, new ApiCallback<Object>() {
                @Override
                public void onSuccess(Object data) {
                    // no-op
                }

                @Override
                public void onError(int code, String msg) {
                    // SRS on_unpublish callback will also end the room
                }
            });
        }
        binding.tvStatus.setText(R.string.state_ended);
        finish();
    }

    private void stopPlayback() {
        if (playerManager != null) {
            playerManager.release();
            playerManager = null;
        }
    }

    /** RootEncoder 推流状态回调（仅真机模式）：根据状态码更新推流状态文案、按钮文字/透明度，推流成功进入我的直播间。 */
    @Override
    public void onState(String state, String msg) {
        if (ending || binding == null || hostPushMode) {
            return;
        }
        switch (state) {
            case "CONNECTING":
                binding.tvStatus.setText(R.string.state_connecting);
                break;
            case "PUSHING":
                binding.tvStatus.setText(R.string.state_pushing);
                binding.btnStartStop.setEnabled(true);
                binding.btnStartStop.setAlpha(1f);
                binding.btnStartStop.setText(R.string.btn_end_push);
                enterLiveMode();
                break;
            case "RETRYING":
                binding.tvStatus.setText(getString(R.string.state_retrying) + " " + msg);
                binding.btnStartStop.setEnabled(false);
                binding.btnStartStop.setAlpha(0.5f);
                break;
            case "FAILED":
                binding.tvStatus.setText(getString(R.string.state_failed) + "：" + msg);
                binding.btnStartStop.setEnabled(true);
                binding.btnStartStop.setAlpha(1f);
                binding.btnStartStop.setText(R.string.btn_start_push);
                break;
            case "STOPPED":
                binding.tvStatus.setText(R.string.state_ended);
                binding.btnStartStop.setEnabled(true);
                binding.btnStartStop.setAlpha(1f);
                binding.btnStartStop.setText(R.string.btn_start_push);
                break;
            default:
                break;
        }
    }

    // ---- DanmakuSocketClient.Listener ----

    @Override
    public void onOpen() {
    }

    @Override
    public void onClosed() {
    }

    @Override
    public void onDanmaku(Danmaku danmaku) {
        if (chatAdapter != null) {
            chatAdapter.add(ChatItem.danmaku(danmaku));
        }
    }

    @Override
    public void onViewerCount(int count) {
        if (binding != null) {
            binding.tvViewerCount.setText(getString(R.string.viewers_fmt, count));
        }
    }

    @Override
    public void onRoomStatus(int status) {
        if (status == 2 && binding != null && !ending) {
            binding.tvStatus.setText(R.string.state_ended);
        }
    }

    @Override
    public void onGift(GiftEvent gift) {
        if (chatAdapter != null) {
            chatAdapter.add(ChatItem.gift(gift));
        }
        showGiftBanner(gift);
    }

    @Override
    public void onJoin(String nickname) {
        if (chatAdapter != null) {
            chatAdapter.add(ChatItem.join(nickname));
        }
    }

    @Override
    public void onError(int code, String msg) {
        UiUtil.toast(this, msg);
    }

    /** 推流中按系统返回键弹出结束确认框，防止主播误触返回直接丢流。 */
    @Override
    public void onBackPressed() {
        if (hostPushMode ? hostPushing : (pusherManager != null && pusherManager.isStreaming())) {
            confirmEnd();
        } else {
            super.onBackPressed();
        }
    }

    /** 课程阶段不做后台推流：Activity 切后台（onStop）时若仍在推流则主动结束直播并释放摄像头/麦克风。 */
    @Override
    protected void onStop() {
        super.onStop();
        // 课程阶段不做后台推流：切后台即结束直播
        if (!isFinishing()) {
            if (hostPushMode ? hostPushing : (pusherManager != null && pusherManager.isStreaming())) {
                endLive();
            }
        } else {
            stopSocket();
            stopPlayback();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacksAndMessages(null);
        stopSocket();
        stopPlayback();
        if (hostPushMode && hostPushing) {
            hostAgent.stop();
        }
        chatAdapter = null;
        if (pusherManager != null) {
            pusherManager.release();
            pusherManager = null;
        }
        binding = null;
    }
}
