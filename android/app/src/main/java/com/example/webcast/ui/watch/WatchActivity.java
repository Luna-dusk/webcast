package com.example.webcast.ui.watch;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.View;
import android.view.inputmethod.InputMethodManager;

import androidx.appcompat.app.AppCompatActivity;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.LinearLayoutManager;

import com.bumptech.glide.Glide;
import com.example.webcast.BuildConfig;
import com.example.webcast.R;
import com.example.webcast.data.api.ApiCallback;
import com.example.webcast.data.local.TokenStore;
import com.example.webcast.data.model.Danmaku;
import com.example.webcast.data.model.FollowResp;
import com.example.webcast.data.model.GiftEvent;
import com.example.webcast.data.model.GiftSendResp;
import com.example.webcast.data.model.GiftVo;
import com.example.webcast.data.model.RoomDetail;
import com.example.webcast.data.model.User;
import com.example.webcast.data.repo.GiftRepository;
import com.example.webcast.data.repo.RoomRepository;
import com.example.webcast.data.repo.UserRepository;
import com.example.webcast.databinding.ActivityWatchBinding;
import com.example.webcast.databinding.DialogGiftBinding;
import com.example.webcast.media.PlayerManager;
import com.example.webcast.ui.login.LoginActivity;
import com.example.webcast.util.UiUtil;
import com.example.webcast.ws.DanmakuSocketClient;
import com.google.android.material.bottomsheet.BottomSheetDialog;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 观众观看页（拉流端 + 直播间互动页）。
 * <p>
 * 核心流程：
 * 1) 接收列表传来的 roomId，调用 GET /api/rooms/{id} 拉取最新房间详情（校验 status==1、获取 flvUrl/hlsUrl）；
 * 2) 拉流：用 ExoPlayer（PlayerManager）拉取音视频流在 PlayerView 渲染；
 * 3) 弹幕：连接 WebSocket（/ws/live）接收实时弹幕/礼物/人数/下播通知，同时支持发送弹幕和送礼、关注；
 * 4) 资源释放与异常反馈：onStop/onDestroy 释放播放器与 WebSocket；对加载中、拉流失败、房间不存在、直播结束均有明确 UI 提示。
 */
public class WatchActivity extends AppCompatActivity implements DanmakuSocketClient.Listener {

    private static final String EXTRA_ROOM_ID = "room_id";

    public static void start(Context context, long roomId) {
        Intent intent = new Intent(context, WatchActivity.class);
        intent.putExtra(EXTRA_ROOM_ID, roomId);
        context.startActivity(intent);
    }

    private ActivityWatchBinding binding;
    private final RoomRepository roomRepository = new RoomRepository();
    private final UserRepository userRepository = new UserRepository();
    private final GiftRepository giftRepository = new GiftRepository();
    private final Handler main = new Handler(Looper.getMainLooper());

    private RoomDetail room;
    private PlayerManager playerManager;
    private DanmakuSocketClient socketClient;
    private ChatAdapter chatAdapter;
    private long roomId;
    private boolean ended;
    private boolean started;
    private boolean followed;
    private long followerCount;

    private List<GiftVo> giftCache;
    private BottomSheetDialog giftDialog;
    private DialogGiftBinding giftDialogBinding;
    private GiftAdapter giftAdapter;
    private int selectedGiftIndex = 0;
    private long currentBalance = -1;
    private boolean giftSending;

    private final Runnable hideGiftBanner = () -> {
        if (binding != null) {
            binding.tvGiftBanner.setVisibility(View.GONE);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        binding = ActivityWatchBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        roomId = getIntent().getLongExtra(EXTRA_ROOM_ID, 0);

        binding.recyclerChat.setLayoutManager(new LinearLayoutManager(this));
        chatAdapter = new ChatAdapter(binding.recyclerChat);
        binding.recyclerChat.setAdapter(chatAdapter);

        // 关闭按钮与错误遮罩上的「返回」按钮：关闭当前观看页（会触发 onStop/onDestroy 释放资源）
        binding.btnClose.setOnClickListener(v -> finish());
        binding.btnErrorBack.setOnClickListener(v -> finish());
        // 错误遮罩上的「重试」按钮：尚未拿到详情则重新请求详情，已拿到详情但拉流失败则重新拉流
        binding.btnRetry.setOnClickListener(v -> {
            if (room == null) {
                loadRoom();
            } else if (!ended) {
                startPlayer();
            }
        });
        binding.btnSend.setOnClickListener(v -> sendDanmaku());
        binding.btnFollow.setOnClickListener(v -> toggleFollow());
        binding.btnGift.setOnClickListener(v -> openGiftPanel());

        loadRoom();
    }

    /** 根据 roomId 请求后端获取最新房间详情，不盲信列表页缓存的旧状态。 */
    private void loadRoom() {
        showLoading(); // 显示转圈 ProgressBar，避免白屏
        roomRepository.roomDetail(roomId, new ApiCallback<RoomDetail>() {
            @Override
            public void onSuccess(RoomDetail data) {
                room = data;
                followed = data.followed;
                followerCount = data.anchorFollowerCount;
                bindHeader();
                // 若点进来时房间刚好下播（status != 1），直接展示「直播已结束」遮罩，不去拉一个死流
                if (data.status != 1) {
                    showEnded(getString(R.string.state_room_ended));
                    return;
                }
                hideLoading();
                loadHistory();
                if (started) {
                    startPlaybackAndSocket();
                }
            }

            @Override
            public void onError(int code, String msg) {
                // 登录过期：清理 token 并回登录页
                if (code == 40101) {
                    TokenStore.clear();
                    startActivity(new Intent(WatchActivity.this, LoginActivity.class));
                    finish();
                    return;
                }
                // 40402 表示房间不存在，重试无意义所以隐藏「重试」按钮；其余网络错误都显示「重试」按钮
                boolean retry = code != 40402;
                showError(code == 40402 ? getString(R.string.state_room_not_found) : msg, retry);
            }
        });
    }

    private void bindHeader() {
        binding.tvAnchorName.setText(room.anchorNickname);
        binding.tvAnchorSub.setText(getString(R.string.fans_fmt, followerCount));
        binding.tvViewerCount.setText(getString(R.string.viewers_fmt, room.viewerCount));
        Glide.with(this)
                .load(room.anchorAvatar)
                .placeholder(R.drawable.ic_avatar_default)
                .error(R.drawable.ic_avatar_default)
                .circleCrop()
                .into(binding.ivAnchorAvatar);
        updateFollowUi();
    }

    private void updateFollowUi() {
        if (followed) {
            binding.btnFollow.setText(R.string.btn_followed);
            binding.btnFollow.setBackgroundResource(R.drawable.bg_pill_gray);
            binding.btnFollow.setTextColor(getColor(R.color.text_secondary));
        } else {
            binding.btnFollow.setText(R.string.btn_follow);
            binding.btnFollow.setBackgroundResource(R.drawable.bg_pill_brand);
            binding.btnFollow.setTextColor(getColor(R.color.white));
        }
    }

    private void toggleFollow() {
        if (room == null) {
            return;
        }
        ApiCallback<FollowResp> cb = new ApiCallback<FollowResp>() {
            @Override
            public void onSuccess(FollowResp data) {
                followed = data.followed;
                followerCount = data.followerCount;
                updateFollowUi();
                binding.tvAnchorSub.setText(getString(R.string.fans_fmt, followerCount));
                UiUtil.toast(WatchActivity.this, followed ? "已关注" : "已取消关注");
            }

            @Override
            public void onError(int code, String msg) {
                UiUtil.toast(WatchActivity.this, msg);
            }
        };
        if (followed) {
            userRepository.unfollow(room.anchorId, cb);
        } else {
            userRepository.follow(room.anchorId, cb);
        }
    }

    /** 拉取最近 50 条历史弹幕填充聊天区（新用户进房也能看到之前聊的内容）。 */
    private void loadHistory() {
        roomRepository.danmakuHistory(roomId, 50, 0, new ApiCallback<List<Danmaku>>() {
            @Override
            public void onSuccess(List<Danmaku> data) {
                List<ChatItem> items = new ArrayList<>();
                if (data != null) {
                    for (Danmaku d : data) {
                        items.add(ChatItem.danmaku(d));
                    }
                }
                chatAdapter.setAll(items);
            }

            @Override
            public void onError(int code, String msg) {
                // history is optional; live messages still work via WebSocket
            }
        });
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        if (room != null && room.status == 1 && !ended) {
            startPlaybackAndSocket();
        }
    }

    private void startPlaybackAndSocket() {
        startPlayer();
        startSocket();
    }

    /** 启动拉流播放：优先 HTTP-FLV（flvUrl），缺失时回退 HLS（hlsUrl），在 PlayerView 渲染画面。 */
    private void startPlayer() {
        String url = room == null ? null : PlayerManager.choosePlayUrl(room.flvUrl, room.hlsUrl);
        if (TextUtils.isEmpty(url)) {
            return;
        }
        showLoading(); // 拉流起播阶段显示加载动画
        if (playerManager == null) {
            playerManager = new PlayerManager(this, binding.playerView, playerListener);
        }
        playerManager.play(url);
    }

    /** ExoPlayer 播放状态回调：首帧就绪隐藏转圈；流结束显示结束遮罩；拉流报错显示「重试 + 返回」按钮。 */
    private final Player.Listener playerListener = new Player.Listener() {
        @Override
        public void onPlaybackStateChanged(int state) {
            if (state == Player.STATE_READY) {
                // 媒体缓冲就绪、即将开始渲染画面：隐藏 loading 遮罩
                hideLoading();
            } else if (state == Player.STATE_ENDED && !ended) {
                // HTTP-FLV 流被服务端关闭（如主播下播）且尚未收到结束消息时，同样弹出结束提示
                showEnded(getString(R.string.state_room_ended));
            }
        }

        @Override
        public void onPlayerError(PlaybackException error) {
            // 网络异常、流地址不可达、解码错误：显示具体错误码与「重试」按钮，绝不白屏无反馈
            showError(getString(R.string.state_play_error) + "：" + error.getErrorCodeName(), true);
        }
    };

    /** 建立房间弹幕 WebSocket 连接（URL 携带 JWT token 与 roomId 供服务端握手鉴权）。 */
    private void startSocket() {
        if (socketClient != null) {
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
        String url = base + "ws/live?token=" + encoded + "&roomId=" + roomId;
        socketClient = new DanmakuSocketClient(url, this);
        socketClient.connect();
    }

    /**
     * 发送弹幕：客户端只通过 WebSocket 把文本 content 发给服务端，不在本地立即上屏。
     * 等服务端校验通过并广播回来后走 onDanmaku 回调上屏（保证自己看到的和别人看到的完全一致）。
     */
    private void sendDanmaku() {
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

    // ---- Gift panel ----

    private void openGiftPanel() {
        if (room == null || ended) {
            return;
        }
        hideKeyboard();
        if (currentBalance < 0) {
            User cached = TokenStore.getUser();
            if (cached != null) {
                currentBalance = cached.diamonds;
            }
        }
        userRepository.me(new ApiCallback<User>() {
            @Override
            public void onSuccess(User data) {
                currentBalance = data.diamonds;
                TokenStore.updateUser(data);
                updateGiftBalance();
            }

            @Override
            public void onError(int code, String msg) {
                // keep cached balance
            }
        });
        if (giftCache != null) {
            showGiftDialog();
            return;
        }
        giftRepository.gifts(new ApiCallback<List<GiftVo>>() {
            @Override
            public void onSuccess(List<GiftVo> data) {
                giftCache = data == null ? new ArrayList<>() : data;
                showGiftDialog();
            }

            @Override
            public void onError(int code, String msg) {
                UiUtil.toast(WatchActivity.this, msg);
            }
        });
    }

    private void hideKeyboard() {
        if (binding == null) {
            return;
        }
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(binding.etDanmaku.getWindowToken(), 0);
        }
        binding.etDanmaku.clearFocus();
    }

    private void showGiftDialog() {
        if (isFinishing() || giftCache == null || giftCache.isEmpty()) {
            return;
        }
        giftDialog = new BottomSheetDialog(this);
        giftDialogBinding = DialogGiftBinding.inflate(getLayoutInflater());
        giftDialog.setContentView(giftDialogBinding.getRoot());
        giftDialogBinding.recyclerGifts.setLayoutManager(new GridLayoutManager(this, 4));
        selectedGiftIndex = 0;
        giftAdapter = new GiftAdapter((position, gift) -> {
            selectedGiftIndex = position;
            updateGiftSelectedText();
        });
        giftAdapter.setGifts(giftCache);
        giftDialogBinding.recyclerGifts.setAdapter(giftAdapter);
        updateGiftBalance();
        updateGiftSelectedText();
        giftDialogBinding.btnSendGift.setOnClickListener(v -> sendSelectedGift());
        giftDialog.setOnDismissListener(d -> {
            giftDialog = null;
            giftDialogBinding = null;
            giftAdapter = null;
        });
        giftDialog.show();
    }

    private void updateGiftBalance() {
        if (giftDialogBinding == null) {
            return;
        }
        if (currentBalance >= 0) {
            giftDialogBinding.tvBalance.setText(getString(R.string.gift_balance_fmt, currentBalance));
        } else {
            giftDialogBinding.tvBalance.setText("…");
        }
    }

    private void updateGiftSelectedText() {
        if (giftDialogBinding == null || giftCache == null || selectedGiftIndex < 0
                || selectedGiftIndex >= giftCache.size()) {
            return;
        }
        GiftVo gift = giftCache.get(selectedGiftIndex);
        giftDialogBinding.tvSelectedGift.setText(gift.name + " · "
                + getString(R.string.gift_price_fmt, gift.price));
    }

    private void sendSelectedGift() {
        if (giftSending || giftCache == null || selectedGiftIndex < 0 || selectedGiftIndex >= giftCache.size()) {
            return;
        }
        GiftVo gift = giftCache.get(selectedGiftIndex);
        giftSending = true;
        if (giftDialogBinding != null) {
            giftDialogBinding.btnSendGift.setEnabled(false);
        }
        giftRepository.sendGift(roomId, gift.id, 1, new ApiCallback<GiftSendResp>() {
            @Override
            public void onSuccess(GiftSendResp data) {
                giftSending = false;
                currentBalance = data.diamonds;
                User stored = TokenStore.getUser();
                if (stored != null) {
                    stored.diamonds = data.diamonds;
                    TokenStore.updateUser(stored);
                }
                updateGiftBalance();
                UiUtil.toast(WatchActivity.this, getString(R.string.gift_sent_toast));
                if (giftDialog != null) {
                    giftDialog.dismiss();
                }
            }

            @Override
            public void onError(int code, String msg) {
                giftSending = false;
                if (giftDialogBinding != null) {
                    giftDialogBinding.btnSendGift.setEnabled(true);
                }
                UiUtil.toast(WatchActivity.this, msg);
            }
        });
    }

    private void showGiftBanner(GiftEvent gift) {
        String text = "🎁 " + (gift.nickname == null ? "" : gift.nickname)
                + " 送出 " + (gift.giftName == null ? "" : gift.giftName)
                + " " + (gift.giftIcon == null ? "" : gift.giftIcon)
                + " ×" + gift.count;
        binding.tvGiftBanner.setText(text);
        binding.tvGiftBanner.setVisibility(View.VISIBLE);
        main.removeCallbacks(hideGiftBanner);
        main.postDelayed(hideGiftBanner, 2500);
    }

    @Override
    protected void onStop() {
        super.onStop();
        stopPlaybackAndSocket();
    }

    /** 退出/切后台时释放播放器与 WebSocket 连接：释放解码资源并把人数从房间在线统计中移除。 */
    private void stopPlaybackAndSocket() {
        if (playerManager != null) {
            playerManager.release(); // 释放 ExoPlayer 编解码器与音频资源
            playerManager = null;
        }
        binding.playerView.setPlayer(null); // 解除 PlayerView 对播放器的持有引用
        if (socketClient != null) {
            socketClient.close();
            socketClient = null;
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        main.removeCallbacksAndMessages(null);
        stopPlaybackAndSocket();
        if (giftDialog != null) {
            giftDialog.dismiss();
            giftDialog = null;
        }
    }

    private void showLoading() {
        binding.loadingView.setVisibility(View.VISIBLE);
        binding.errorView.setVisibility(View.GONE);
    }

    private void hideLoading() {
        binding.loadingView.setVisibility(View.GONE);
    }

    private void showError(String msg, boolean retry) {
        binding.loadingView.setVisibility(View.GONE);
        binding.errorView.setVisibility(View.VISIBLE);
        binding.tvError.setText(msg);
        binding.btnRetry.setVisibility(retry ? View.VISIBLE : View.GONE);
    }

    /** 展示「直播已结束」遮罩：关闭播放与弹幕连接、人数清零、禁止关注，只保留返回按钮。 */
    private void showEnded(String msg) {
        ended = true;
        if (playerManager != null) {
            playerManager.release();
            playerManager = null;
        }
        binding.playerView.setPlayer(null);
        if (socketClient != null) {
            socketClient.close();
            socketClient = null;
        }
        binding.tvAnchorSub.setText(R.string.state_room_ended);
        binding.tvViewerCount.setText(getString(R.string.viewers_fmt, 0));
        binding.btnFollow.setEnabled(false);
        showError(msg, false);
    }

    // ---- DanmakuSocketClient.Listener ----

    @Override
    public void onOpen() {
        // connected
    }

    @Override
    public void onClosed() {
        if (!ended) {
            UiUtil.toast(this, getString(R.string.state_ws_disconnected));
        }
    }

    /** 收到服务端广播的实时弹幕：插入 RecyclerView 尾部并自动滚动到底部。 */
    @Override
    public void onDanmaku(Danmaku danmaku) {
        chatAdapter.add(ChatItem.danmaku(danmaku));
    }

    /** 观看人数变更推送：实时刷新右上角「xx 人观看」。 */
    @Override
    public void onViewerCount(int count) {
        binding.tvViewerCount.setText(getString(R.string.viewers_fmt, count));
    }

    /** 房间状态推送：status=2 表示主播已结束直播，所有观众端实时弹出「直播已结束」。 */
    @Override
    public void onRoomStatus(int status) {
        if (status == 2) {
            showEnded(getString(R.string.state_room_ended));
        }
    }

    /** 礼物广播：聊天区插入礼物消息，并在视频顶部弹出礼物横幅（2.5 秒后自动隐藏）。 */
    @Override
    public void onGift(GiftEvent gift) {
        chatAdapter.add(ChatItem.gift(gift));
        showGiftBanner(gift);
    }

    /** 进房广播：聊天区显示「xxx 来了」。 */
    @Override
    public void onJoin(String nickname) {
        chatAdapter.add(ChatItem.join(nickname));
    }

    @Override
    public void onError(int code, String msg) {
        UiUtil.toast(this, msg);
    }
}
