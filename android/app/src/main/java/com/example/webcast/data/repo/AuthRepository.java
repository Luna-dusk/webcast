package com.example.webcast.data.repo;

import com.example.webcast.data.api.ApiCallback;
import com.example.webcast.data.api.ApiClient;
import com.example.webcast.data.api.ApiUtil;
import com.example.webcast.data.model.LoginReq;
import com.example.webcast.data.model.LoginResp;
import com.example.webcast.data.model.RegisterReq;
import com.example.webcast.data.model.User;

public class AuthRepository {

    public void login(String username, String password, ApiCallback<LoginResp> cb) {
        ApiUtil.enqueue(ApiClient.api().login(new LoginReq(username, password)), cb);
    }

    public void register(String username, String password, String nickname, int role,
                         ApiCallback<LoginResp> cb) {
        ApiUtil.enqueue(ApiClient.api().register(new RegisterReq(username, password, nickname, role)), cb);
    }

    public void me(ApiCallback<User> cb) {
        ApiUtil.enqueue(ApiClient.api().me(), cb);
    }
}
