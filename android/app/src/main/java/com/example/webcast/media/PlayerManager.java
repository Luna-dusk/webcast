package com.example.webcast.media;

import android.content.Context;

import androidx.media3.common.MediaItem;
import androidx.media3.common.MimeTypes;
import androidx.media3.common.Player;
import androidx.media3.exoplayer.DefaultLoadControl;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.ui.PlayerView;

/**
 * Media3 ExoPlayer 拉流播放封装：优先 HTTP-FLV 低延迟拉流（小缓冲配置），兼容 HLS 兜底。
 * 直播间观看页和首页卡片静音预览共用 {@link #createLowLatencyPlayer(Context)} 创建低延迟播放器。
 */
public class PlayerManager {

    /**
     * 创建低延迟直播播放器：缩小起播缓冲与最大缓冲，避免在推流抖动时积压十几秒画面。
     * 首页卡片预览与直播间观看共用。
     */
    public static ExoPlayer createLowLatencyPlayer(Context context) {
        DefaultLoadControl loadControl = new DefaultLoadControl.Builder()
                // minBuffer >= bufferForPlaybackAfterRebuffer 是 Media3 的硬约束
                .setBufferDurationsMs(600, 1500, 200, 600)
                .setPrioritizeTimeOverSizeThresholds(true)
                .build();
        return new ExoPlayer.Builder(context)
                .setLoadControl(loadControl)
                .build();
    }

    /**
     * 构建媒体项：如果 URL 指向 .flv 流，显式指定 MimeTypes.VIDEO_FLV，
     * 让 ExoPlayer 直接使用 ProgressiveMediaSource + FlvExtractor 解析流式 FLV 标签（无需下载整个文件）。
     */
    public static MediaItem buildMediaItem(String url) {
        MediaItem.Builder builder = new MediaItem.Builder().setUri(url);
        if (url != null && url.contains(".flv")) {
            builder.setMimeType(MimeTypes.VIDEO_FLV);
        }
        return builder.build();
    }

    /** 优先取 HTTP-FLV，缺失时回退 HLS。 */
    public static String choosePlayUrl(String flvUrl, String hlsUrl) {
        if (flvUrl != null && !flvUrl.trim().isEmpty()) {
            return flvUrl;
        }
        return hlsUrl;
    }

    private final ExoPlayer player;

    public PlayerManager(Context context, PlayerView playerView, Player.Listener listener) {
        player = createLowLatencyPlayer(context);
        if (listener != null) {
            player.addListener(listener);
        }
        playerView.setPlayer(player);
    }

    /** 设置播放地址并准备播放（prepare 后立即进入拉流缓冲，达到起播阈值自动出画面出声）。 */
    public void play(String url) {
        player.setMediaItem(buildMediaItem(url));
        player.setPlayWhenReady(true);
        player.prepare();
    }

    /** 停止播放但保留播放器实例（暂不使用，统一在退出页面时调用 release）。 */
    public void stop() {
        player.setPlayWhenReady(false);
        player.stop();
    }

    /** 释放 ExoPlayer 全部资源（解码器、音频焦点、内部线程）。退出直播间必须调用。 */
    public void release() {
        player.release();
    }
}
