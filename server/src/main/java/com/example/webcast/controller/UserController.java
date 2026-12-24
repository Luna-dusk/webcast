package com.example.webcast.controller;

import com.example.webcast.common.ApiResponse;
import com.example.webcast.common.UserContext;
import com.example.webcast.dto.FollowResp;
import com.example.webcast.dto.FollowUserVo;
import com.example.webcast.dto.UpdateProfileReq;
import com.example.webcast.dto.UserVo;
import com.example.webcast.service.AuthService;
import com.example.webcast.service.FollowService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/users")
public class UserController {

    private final AuthService authService;
    private final FollowService followService;

    public UserController(AuthService authService, FollowService followService) {
        this.authService = authService;
        this.followService = followService;
    }

    @GetMapping("/me")
    public ApiResponse<UserVo> me() {
        return ApiResponse.ok(authService.me(UserContext.get()));
    }

    @PutMapping("/me")
    public ApiResponse<UserVo> updateMe(@Valid @RequestBody UpdateProfileReq req) {
        return ApiResponse.ok(authService.updateProfile(UserContext.get(), req));
    }

    @GetMapping("/me/following")
    public ApiResponse<List<FollowUserVo>> following() {
        return ApiResponse.ok(followService.listFollowing(UserContext.get()));
    }

    @PostMapping("/{id}/follow")
    public ApiResponse<FollowResp> follow(@PathVariable Long id) {
        return ApiResponse.ok(followService.follow(UserContext.get(), id));
    }

    @DeleteMapping("/{id}/follow")
    public ApiResponse<FollowResp> unfollow(@PathVariable Long id) {
        return ApiResponse.ok(followService.unfollow(UserContext.get(), id));
    }
}
