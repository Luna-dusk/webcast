package com.example.webcast.data.repo;

import com.example.webcast.data.api.ApiCallback;
import com.example.webcast.data.api.ApiClient;
import com.example.webcast.data.api.ApiUtil;
import com.example.webcast.data.model.FollowResp;
import com.example.webcast.data.model.FollowUser;
import com.example.webcast.data.model.UpdateProfileReq;
import com.example.webcast.data.model.User;

import java.util.List;

public class UserRepository {

    public void me(ApiCallback<User> cb) {
        ApiUtil.enqueue(ApiClient.api().me(), cb);
    }

    public void updateProfile(String username, String nickname, ApiCallback<User> cb) {
        ApiUtil.enqueue(ApiClient.api().updateProfile(new UpdateProfileReq(username, nickname)), cb);
    }

    public void following(ApiCallback<List<FollowUser>> cb) {
        ApiUtil.enqueue(ApiClient.api().following(), cb);
    }

    public void follow(long userId, ApiCallback<FollowResp> cb) {
        ApiUtil.enqueue(ApiClient.api().follow(userId), cb);
    }

    public void unfollow(long userId, ApiCallback<FollowResp> cb) {
        ApiUtil.enqueue(ApiClient.api().unfollow(userId), cb);
    }
}
