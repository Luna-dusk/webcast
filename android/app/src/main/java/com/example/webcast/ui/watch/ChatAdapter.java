package com.example.webcast.ui.watch;

import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.LayoutInflater;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import com.example.webcast.data.model.Danmaku;
import com.example.webcast.data.model.GiftEvent;
import com.example.webcast.databinding.ItemChatBinding;

import java.util.ArrayList;
import java.util.List;

/**
 * 直播间聊天区适配器（观众端弹幕列表与主播端弹幕浮层共用）。
 * <p>
 * 支持三种消息混排：普通弹幕（带「主播」/「观众」彩色徽标）、进房提示（xxx 来了）、礼物消息。
 * 性能与体验保障：
 * <ul>
 *   <li>内存列表上限 MAX_ITEMS = 200 条，超出后移除最早的旧消息并通知 RecyclerView 删除对应项，防止长时间观看 OOM；</li>
 *   <li>新消息到达后自动滚动到底部（120ms 延迟防抖合并，等布局完成再滚且避免高频刷新卡顿）；</li>
 *   <li>用 SpannableStringBuilder 富文本在同一 TextView 里绘制彩色徽标与彩色昵称，减少多控件嵌套开销。</li>
 * </ul>
 */
public class ChatAdapter extends RecyclerView.Adapter<ChatAdapter.VH> {

    // 聊天列表最多保留 200 条消息，超出自动淘汰最旧消息（题目要求的「消息较多时性能基本可用」保障之一）
    private static final int MAX_ITEMS = 200;
    private static final int COLOR_JOIN = 0xFF8A8A99;
    private static final int COLOR_NICKNAME_BLUE = 0xFF9AD8FF;
    private static final int COLOR_NICKNAME_PINK = 0xFFFF8FA3;
    private static final int COLOR_BADGE_VIEWER_BG = 0xFF2B3F66;
    private static final int COLOR_BADGE_ANCHOR_BG = 0xFF5A2434;
    private static final int COLOR_BADGE_VIEWER_TEXT = 0xFFB8DCFF;
    private static final int COLOR_BADGE_ANCHOR_TEXT = 0xFFFFB3C1;
    private static final int COLOR_GIFT = Color.parseColor("#FFC94D");

    private final List<ChatItem> items = new ArrayList<>();
    private final RecyclerView recyclerView;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean scrollPending;

    public ChatAdapter(RecyclerView recyclerView) {
        this.recyclerView = recyclerView;
    }

    /**
     * 添加一条新消息（实时弹幕/进房/礼物调用）：
     * 插入尾部 -> 超出 200 条则移除头部旧消息并通知删除 -> 通知插入新项 -> 安排自动滚动。
     */
    public void add(ChatItem item) {
        if (item == null) {
            return;
        }
        items.add(item);
        int removed = 0;
        while (items.size() > MAX_ITEMS) {
            items.remove(0);
            removed++;
        }
        if (removed > 0) {
            notifyItemRangeRemoved(0, removed); // 数据源和 Adapter 通知严格同步，避免 IndexOutOfBounds
        }
        notifyItemInserted(items.size() - 1);
        scheduleScroll();
    }

    /** 全量替换列表（用于初始加载最近 50 条历史弹幕时一次性填充）。 */
    public void setAll(List<ChatItem> list) {
        items.clear();
        if (list != null) {
            for (ChatItem item : list) {
                if (item != null) {
                    items.add(item);
                }
            }
            while (items.size() > MAX_ITEMS) {
                items.remove(0);
            }
        }
        notifyDataSetChanged();
        scheduleScroll();
    }

    /**
     * 自动滚动到最新消息（防抖合并）：
     * 120ms 内连续来多条消息只触发一次滚动；延迟执行是为了等新插入的 item 测量布局完成，确保准确滚到底。
     */
    private void scheduleScroll() {
        if (scrollPending) {
            return;
        }
        scrollPending = true;
        main.postDelayed(() -> {
            scrollPending = false;
            if (!items.isEmpty()) {
                recyclerView.scrollToPosition(items.size() - 1); // 滚动到最后一项（索引 size - 1）
            }
        }, 120);
    }

    @NonNull
    @Override
    public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
        ItemChatBinding b = ItemChatBinding.inflate(LayoutInflater.from(parent.getContext()), parent, false);
        return new VH(b);
    }

    @Override
    public void onBindViewHolder(@NonNull VH holder, int position) {
        ChatItem item = items.get(position);
        if (item.type == ChatItem.TYPE_DANMAKU && item.danmaku != null) {
            bindDanmaku(holder, item.danmaku);
        } else if (item.type == ChatItem.TYPE_GIFT && item.gift != null) {
            bindGift(holder, item.gift);
        } else {
            String nick = item.joinNickname == null ? "" : item.joinNickname;
            holder.b.tvChat.setText(nick + " 来了");
            holder.b.tvChat.setTextColor(COLOR_JOIN);
        }
    }

    /** 绑定单条弹幕：根据服务端返回的 role 字段绘制「主播」或「观众」徽标与昵称颜色。 */
    private void bindDanmaku(VH holder, Danmaku d) {
        boolean anchor = d.role == 1; // role=1 为房主（主播），role=0 为观众（由服务端判定）
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int start = sb.length();
        sb.append(anchor ? " 主播 " : " 观众 ");
        sb.setSpan(new BackgroundColorSpan(anchor ? COLOR_BADGE_ANCHOR_BG : COLOR_BADGE_VIEWER_BG),
                start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new ForegroundColorSpan(anchor ? COLOR_BADGE_ANCHOR_TEXT : COLOR_BADGE_VIEWER_TEXT),
                start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.setSpan(new StyleSpan(Typeface.BOLD), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append(" ");
        start = sb.length();
        String nickname = d.nickname == null ? "" : d.nickname;
        sb.append(nickname);
        sb.setSpan(new ForegroundColorSpan(anchor ? COLOR_NICKNAME_PINK : COLOR_NICKNAME_BLUE),
                start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append("：");
        sb.append(d.content == null ? "" : d.content);
        holder.b.tvChat.setText(sb);
        holder.b.tvChat.setTextColor(Color.WHITE);
    }

    private void bindGift(VH holder, GiftEvent g) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        sb.append("🎁 ");
        int start = sb.length();
        String nickname = g.nickname == null ? "" : g.nickname;
        sb.append(nickname);
        sb.setSpan(new ForegroundColorSpan(COLOR_NICKNAME_BLUE), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append(" 送出 ").append(g.giftName == null ? "" : g.giftName)
                .append(" ").append(g.giftIcon == null ? "" : g.giftIcon)
                .append(" ×").append(String.valueOf(g.count));
        holder.b.tvChat.setText(sb);
        holder.b.tvChat.setTextColor(COLOR_GIFT);
    }

    @Override
    public int getItemCount() {
        return items.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final ItemChatBinding b;

        VH(ItemChatBinding b) {
            super(b.getRoot());
            this.b = b;
        }
    }
}
