package com.example.webcast.ui.watch;

import com.example.webcast.data.model.Danmaku;
import com.example.webcast.data.model.GiftEvent;

/**
 * 聊天列表项统一模型：用一个类包装弹幕、进房提示、礼物三种类型，
 * 使 ChatAdapter 只需管理一个 RecyclerView 列表即可按时间顺序混合展示这三种消息。
 */
public class ChatItem {

    public static final int TYPE_DANMAKU = 1;
    public static final int TYPE_JOIN = 2;
    public static final int TYPE_GIFT = 3;

    public int type; // 消息类型：1=弹幕，2=进房提示，3=礼物
    public Danmaku danmaku;
    public String joinNickname;
    public GiftEvent gift;

    public static ChatItem danmaku(Danmaku d) {
        ChatItem item = new ChatItem();
        item.type = TYPE_DANMAKU;
        item.danmaku = d;
        return item;
    }

    public static ChatItem join(String nickname) {
        ChatItem item = new ChatItem();
        item.type = TYPE_JOIN;
        item.joinNickname = nickname;
        return item;
    }

    public static ChatItem gift(GiftEvent g) {
        ChatItem item = new ChatItem();
        item.type = TYPE_GIFT;
        item.gift = g;
        return item;
    }
}
