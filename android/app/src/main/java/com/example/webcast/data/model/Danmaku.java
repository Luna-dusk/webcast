package com.example.webcast.data.model;

public class Danmaku {
    public long id;
    public long roomId;
    public long userId;
    public String nickname;
    public int role; // 0=观众 1=主播
    public String content;
    public long ts;
}
