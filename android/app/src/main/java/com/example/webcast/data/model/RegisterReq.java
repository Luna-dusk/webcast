package com.example.webcast.data.model;

public class RegisterReq {
    public String username;
    public String password;
    public String nickname;
    public int role;

    public RegisterReq(String username, String password, String nickname, int role) {
        this.username = username;
        this.password = password;
        this.nickname = nickname;
        this.role = role;
    }
}
