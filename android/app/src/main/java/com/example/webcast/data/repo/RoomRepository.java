package com.example.webcast.data.repo;

import com.example.webcast.data.api.ApiCallback;
import com.example.webcast.data.api.ApiClient;
import com.example.webcast.data.api.ApiUtil;
import com.example.webcast.data.model.CreateRoomReq;
import com.example.webcast.data.model.CreateRoomResp;
import com.example.webcast.data.model.Danmaku;
import com.example.webcast.data.model.PageResp;
import com.example.webcast.data.model.RoomDetail;
import com.example.webcast.data.model.RoomItem;

import java.util.List;

public class RoomRepository {

    public void listLive(boolean following, int page, int size, ApiCallback<PageResp<RoomItem>> cb) {
        ApiUtil.enqueue(ApiClient.api().listRooms("live", following, page, size), cb);
    }

    public void createRoom(String title, ApiCallback<CreateRoomResp> cb) {
        ApiUtil.enqueue(ApiClient.api().createRoom(new CreateRoomReq(title)), cb);
    }

    public void roomDetail(long roomId, ApiCallback<RoomDetail> cb) {
        ApiUtil.enqueue(ApiClient.api().roomDetail(roomId), cb);
    }

    public void endRoom(long roomId, ApiCallback<Object> cb) {
        ApiUtil.enqueue(ApiClient.api().endRoom(roomId), cb);
    }

    public void danmakuHistory(long roomId, int limit, long afterId, ApiCallback<List<Danmaku>> cb) {
        ApiUtil.enqueue(ApiClient.api().danmakuHistory(roomId, limit, afterId), cb);
    }
}
