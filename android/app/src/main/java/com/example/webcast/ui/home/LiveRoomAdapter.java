package com.example.webcast.ui.home;

import android.content.Context;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.recyclerview.widget.DiffUtil;
import androidx.recyclerview.widget.ListAdapter;
import androidx.recyclerview.widget.RecyclerView;

import com.bumptech.glide.Glide;
import com.example.webcast.R;
import com.example.webcast.data.model.RoomItem;
import com.example.webcast.databinding.ItemLiveRoomBinding;
import com.example.webcast.media.PlayerManager;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 直播间卡片列表适配器：继承 ListAdapter 利用内置 DiffUtil 自动做差异更新（局部刷新，避免整表刷新闪烁）。
 * 每个列表项展示：主播头像、@主播昵称、标题、观看人数、「● 直播中」徽标，并内嵌静音 ExoPlayer 直播预览。
 * 通过回调接口 OnItemClick 把点击事件交由 Fragment 处理（跳转 WatchActivity），实现点击解耦。
 */
public class LiveRoomAdapter extends ListAdapter<RoomItem, LiveRoomAdapter.VH> {

    public interface OnItemClick {
        void onClick(RoomItem room);
    }

    private static final DiffUtil.ItemCallback<RoomItem> DIFF = new DiffUtil.ItemCallback<RoomItem>() {
        @Override
        public boolean areItemsTheSame(@NonNull RoomItem a, @NonNull RoomItem b) {
            return a.id == b.id;
        }

        @Override
        public boolean areContentsTheSame(@NonNull RoomItem a, @NonNull RoomItem b) {
            // 只有内容字段真正变化（如观看人数、标题、拉流地址变了）才通知该条目刷新
            return a.viewerCount == b.viewerCount
                    && Objects.equals(a.title, b.title)
                    && Objects.equals(a.coverUrl, b.coverUrl)
                    && Objects.equals(a.anchorNickname, b.anchorNickname)
                    && Objects.equals(a.anchorAvatar, b.anchorAvatar)
                    && Objects.equals(a.hlsUrl, b.hlsUrl)
                    && Objects.equals(a.flvUrl, b.flvUrl);
        }
    };

    private final OnItemClick onClick;
    private final List<VH> attached = new ArrayList<>();

    public LiveRoomAdapter(OnItemClick onClick) {
        super(DIFF);
        this.onClick = onClick;
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemLiveRoomBinding b = ItemLiveRoomBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new VH(b);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        RoomItem r = getItem(position);
        holder.b.tvAnchor.setText("@" + r.anchorNickname);
        holder.b.tvTitle.setText(r.title);
        holder.b.tvViewers.setText(holder.b.getRoot().getContext().getString(R.string.viewers_fmt, r.viewerCount));
        Glide.with(holder.b.ivCover)
                .load(r.coverUrl)
                .placeholder(R.drawable.bg_cover_gradient)
                .error(R.drawable.bg_cover_gradient)
                .into(holder.b.ivCover);
        Glide.with(holder.b.ivAvatar)
                .load(r.anchorAvatar)
                .placeholder(R.drawable.ic_avatar_default)
                .error(R.drawable.ic_avatar_default)
                .circleCrop()
                .into(holder.b.ivAvatar);
        if (!attached.contains(holder)) {
            attached.add(holder);
        }
        bindPreview(holder, r);
        holder.itemView.setOnClickListener(v -> onClick.onClick(r));
    }

    /**
     * 为当前可见卡片绑定静音 ExoPlayer 实时预览：
     * - 播放器复用 holder 上已有的实例（滑动复用时无需反复创建播放器）；
     * - 只有拉流地址 URL 变化时才重新 setMediaItem + prepare，减少重复起播；
     * - 优先使用 HTTP-FLV 低延迟流。
     */
    private void bindPreview(VH holder, RoomItem r) {
        String url = PlayerManager.choosePlayUrl(r.flvUrl, r.hlsUrl);
        if (TextUtils.isEmpty(url)) {
            return;
        }
        if (holder.player == null) {
            Context ctx = holder.itemView.getContext();
            ExoPlayer player = PlayerManager.createLowLatencyPlayer(ctx);
            player.setVolume(0f);
            holder.player = player;
            holder.currentUrl = null;
            holder.b.playerView.setPlayer(player);
        }
        if (!url.equals(holder.currentUrl)) {
            holder.currentUrl = url;
            holder.player.setMediaItem(PlayerManager.buildMediaItem(url));
            holder.player.prepare();
        }
        holder.player.setPlayWhenReady(true);
    }

    /** 释放单个卡片上的播放器：先解除 PlayerView 引用再 release()，最后置空引用防止泄漏。 */
    private void releaseHolder(VH holder) {
        if (holder.player != null) {
            holder.b.playerView.setPlayer(null);
            holder.player.release();
            holder.player = null;
            holder.currentUrl = null;
        }
    }

    /** Release all preview players (e.g. Fragment onPause / tab hidden). */
    public void releasePlayers() {
        for (VH h : new ArrayList<>(attached)) {
            releaseHolder(h);
        }
        attached.clear();
    }

    /** Re-create preview players for visible cards after releasePlayers(). */
    public void restartPreviews() {
        notifyDataSetChanged();
    }

    /** ViewHolder 被 RecyclerView 回收（滑出屏幕等）时释放预览播放器，防止后台残留多个解码器。 */
    @Override
    public void onViewRecycled(@NonNull VH holder) {
        attached.remove(holder);
        releaseHolder(holder);
        super.onViewRecycled(holder);
    }

    static class VH extends RecyclerView.ViewHolder {
        final ItemLiveRoomBinding b;
        ExoPlayer player;
        String currentUrl;

        VH(ItemLiveRoomBinding b) {
            super(b.getRoot());
            this.b = b;
        }
    }
}
