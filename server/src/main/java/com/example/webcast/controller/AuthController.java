package com.example.webcast.controller;

import com.example.webcast.common.ApiResponse;
import com.example.webcast.dto.LoginReq;
import com.example.webcast.dto.LoginResp;
import com.example.webcast.dto.RegisterReq;
import com.example.webcast.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证接口控制器：/api/auth/register（注册）与 /api/auth/login（登录）。
 * 这两个路径在 WebConfig 中被排除在 AuthInterceptor 之外（用户登录前本来就没有 token）。
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    /** 注册新用户，返回 JWT 和用户基本信息。{@code @Valid} 触发请求体上的注解校验。 */
    @PostMapping("/register")
    public ApiResponse<LoginResp> register(@Valid @RequestBody RegisterReq req) {
        return ApiResponse.ok(authService.register(req));
    }

    /** 账号密码登录，成功返回 JWT 和用户基本信息。 */
    @PostMapping("/login")
    public ApiResponse<LoginResp> login(@Valid @RequestBody LoginReq req) {
        return ApiResponse.ok(authService.login(req));
    }
}
