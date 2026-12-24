package com.example.webcast.media;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.view.SurfaceView;

import com.pedro.common.ConnectChecker;
import com.pedro.library.generic.GenericStream;

/**
 * RootEncoder 2.8.2 推流封装类：负责摄像头 + 麦克风采集 -> H.264/AAC 编码 -> RTMP 推流。
 * <p>
 * 通过实现 RootEncoder 的 {@link ConnectChecker} 接口接收网络连接回调，
 * 再统一转换为简洁的状态字符串（CONNECTING / PUSHING / RETRYING / FAILED / STOPPED），
 * 并通过主线程 Handler 回调给界面更新 UI，保证界面始终在主线程刷新。
 */
public class PusherManager implements ConnectChecker {

    public interface Callback {
        void onState(String state, String msg);
    }

    private final GenericStream stream;
    private final SurfaceView surfaceView;
    private final Callback callback;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean prepared;

    public PusherManager(Context context, SurfaceView surfaceView, Callback callback) {
        this.surfaceView = surfaceView;
        this.callback = callback;
        this.stream = new GenericStream(context.getApplicationContext(), this);
        // 设置断线自动重试最多 5 次（每次间隔 3 秒，见 onConnectionFailed）
        this.stream.getStreamClient().setReTries(5);
    }

    /**
     * 初始化编码器参数（调用前必须确保已获得相机和麦克风权限）：
     * - 视频：准备 640x360 @ 15fps、600kbps、GOP 1 秒、旋转 90°，旋转后实际编码输出竖屏 360x640；
     * - 音频：44.1kHz 采样率、立体声、64kbps AAC。
     */
    public boolean prepare() {
        if (prepared) {
            return true;
        }
        // 竖屏：width=640, height=360, rotation=90 -> 输出 360x640；关键帧间隔 1s 降低起播延迟
        boolean videoOk = stream.prepareVideo(640, 360, 600_000, 15, 1, 90);
        boolean audioOk = stream.prepareAudio(44100, true, 64_000, true, true);
        prepared = videoOk && audioOk;
        return prepared;
    }

    /** 开启本地摄像头画面预览（显示在 SurfaceView 上，不推流）。 */
    public void startPreview() {
        if (!prepared || stream.isOnPreview()) {
            return;
        }
        stream.startPreview(surfaceView);
    }

    /** 停止本地预览并关闭摄像头采集。 */
    public void stopPreview() {
        if (stream.isOnPreview()) {
            stream.stopPreview();
        }
    }

    /** 开始往指定 RTMP 推流地址推送音视频流（url 由后端创建房间接口返回，带 token 参数）。 */
    public void startStream(String url) {
        stream.startStream(url);
    }

    /** 停止推流，停止编码器；调用后可再调用 stopPreview() 完全释放摄像头。 */
    public void stopStream() {
        if (stream.isStreaming()) {
            stream.stopStream();
        }
    }

    public boolean isStreaming() {
        return stream.isStreaming();
    }

    /** 彻底释放 RootEncoder 占用的编码器、摄像头、麦克风与 OpenGL 资源（在 Activity onDestroy 调用）。 */
    public void release() {
        try {
            if (stream.isStreaming()) {
                stream.stopStream();
            }
            if (stream.isOnPreview()) {
                stream.stopPreview();
            }
            stream.release();
        } catch (Exception ignored) {
            // release best effort：销毁阶段尽最大努力释放，忽略已释放异常
        }
    }

    /** 将 RootEncoder 的回调线程切回 Android 主线程后再通知 UI 更新状态文案和按钮。 */
    private void post(String state, String msg) {
        main.post(() -> callback.onState(state, msg));
    }

    @Override
    public void onConnectionStarted(String url) {
        post("CONNECTING", "正在连接服务器…");
    }

    @Override
    public void onConnectionSuccess() {
        post("PUSHING", "推流中");
    }

    @Override
    public void onConnectionFailed(String reason) {
        // 连接失败时若重试次数未耗尽，RootEncoder 会在 3 秒后自动重连，界面显示「连接失败，正在重连…」
        if (stream.getStreamClient().reTry(3000, reason, null)) {
            post("RETRYING", reason);
        } else {
            post("FAILED", reason);
        }
    }

    @Override
    public void onDisconnect() {
        post("STOPPED", "推流已结束");
    }

    @Override
    public void onAuthError() {
        // 服务端 on_publish 回调返回非 0（pushToken 错误或房间已结束）导致 SRS 拒绝推流
        post("FAILED", "推流鉴权失败（token 无效）");
    }

    @Override
    public void onAuthSuccess() {
        // no-op
    }

    @Override
    public void onNewBitrate(long bitrate) {
        // optional: update bitrate UI
    }
}
