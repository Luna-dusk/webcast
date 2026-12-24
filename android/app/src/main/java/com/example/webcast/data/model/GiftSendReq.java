package com.example.webcast.data.model;

public class GiftSendReq {
    public String giftId;
    public int count;

    public GiftSendReq(String giftId, int count) {
        this.giftId = giftId;
        this.count = count;
    }
}
