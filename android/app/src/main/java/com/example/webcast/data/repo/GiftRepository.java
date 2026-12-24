package com.example.webcast.data.repo;

import com.example.webcast.data.api.ApiCallback;
import com.example.webcast.data.api.ApiClient;
import com.example.webcast.data.api.ApiUtil;
import com.example.webcast.data.model.GiftSendReq;
import com.example.webcast.data.model.GiftSendResp;
import com.example.webcast.data.model.GiftVo;

import java.util.List;

public class GiftRepository {

    public void gifts(ApiCallback<List<GiftVo>> cb) {
        ApiUtil.enqueue(ApiClient.api().gifts(), cb);
    }

    public void sendGift(long roomId, String giftId, int count, ApiCallback<GiftSendResp> cb) {
        ApiUtil.enqueue(ApiClient.api().sendGift(roomId, new GiftSendReq(giftId, count)), cb);
    }
}
