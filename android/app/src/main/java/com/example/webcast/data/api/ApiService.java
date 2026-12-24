package com.example.webcast.data.api;

import com.example.webcast.data.model.ApiResponse;
import com.example.webcast.data.model.CreateRoomReq;
import com.example.webcast.data.model.CreateRoomResp;
import com.example.webcast.data.model.Danmaku;
import com.example.webcast.data.model.FollowResp;
import com.example.webcast.data.model.FollowUser;
import com.example.webcast.data.model.GiftSendReq;
import com.example.webcast.data.model.GiftSendResp;
import com.example.webcast.data.model.GiftVo;
import com.example.webcast.data.model.LoginReq;
import com.example.webcast.data.model.LoginResp;
import com.example.webcast.data.model.PageResp;
import com.example.webcast.data.model.RegisterReq;
import com.example.webcast.data.model.RoomDetail;
import com.example.webcast.data.model.RoomItem;
import com.example.webcast.data.model.UpdateProfileReq;
import com.example.webcast.data.model.User;

import java.util.List;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.PUT;
import retrofit2.http.Path;
import retrofit2.http.Query;

public interface ApiService {

    @POST("api/auth/login")
    Call<ApiResponse<LoginResp>> login(@Body LoginReq req);

    @POST("api/auth/register")
    Call<ApiResponse<LoginResp>> register(@Body RegisterReq req);

    @GET("api/users/me")
    Call<ApiResponse<User>> me();

    @PUT("api/users/me")
    Call<ApiResponse<User>> updateProfile(@Body UpdateProfileReq req);

    @GET("api/users/me/following")
    Call<ApiResponse<List<FollowUser>>> following();

    @POST("api/users/{id}/follow")
    Call<ApiResponse<FollowResp>> follow(@Path("id") long userId);

    @DELETE("api/users/{id}/follow")
    Call<ApiResponse<FollowResp>> unfollow(@Path("id") long userId);

    @GET("api/rooms")
    Call<ApiResponse<PageResp<RoomItem>>> listRooms(@Query("status") String status,
                                                    @Query("following") boolean following,
                                                    @Query("page") int page,
                                                    @Query("size") int size);

    @POST("api/rooms")
    Call<ApiResponse<CreateRoomResp>> createRoom(@Body CreateRoomReq req);

    @GET("api/rooms/{id}")
    Call<ApiResponse<RoomDetail>> roomDetail(@Path("id") long roomId);

    @POST("api/rooms/{id}/end")
    Call<ApiResponse<Object>> endRoom(@Path("id") long roomId);

    @GET("api/rooms/{id}/danmaku")
    Call<ApiResponse<List<Danmaku>>> danmakuHistory(@Path("id") long roomId,
                                                    @Query("limit") int limit,
                                                    @Query("afterId") long afterId);

    @GET("api/gifts")
    Call<ApiResponse<List<GiftVo>>> gifts();

    @POST("api/rooms/{id}/gifts")
    Call<ApiResponse<GiftSendResp>> sendGift(@Path("id") long roomId, @Body GiftSendReq req);
}
