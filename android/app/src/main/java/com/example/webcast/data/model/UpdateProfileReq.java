package com.example.webcast.data.model;

public class UpdateProfileReq {
    public String username;
    public String nickname;

    public UpdateProfileReq(String username, String nickname) {
        this.username = username;
        this.nickname = nickname;
    }
}
