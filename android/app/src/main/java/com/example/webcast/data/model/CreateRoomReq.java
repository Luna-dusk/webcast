package com.example.webcast.data.model;

public class CreateRoomReq {
    public String title;
    public String coverUrl;

    public CreateRoomReq(String title) {
        this.title = title;
        this.coverUrl = "";
    }
}
