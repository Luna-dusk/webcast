package com.example.webcast.data.model;

public class RoomDetail {
    public long id;
    public String title;
    public String coverUrl;
    public long anchorId;
    public String anchorNickname;
    public String anchorAvatar;
    public int viewerCount;
    public int status; // 0=已创建 1=直播中 2=已结束
    public String streamName;
    public String hlsUrl;
    public String flvUrl;
    public boolean followed;
    public long anchorFollowerCount;
}
