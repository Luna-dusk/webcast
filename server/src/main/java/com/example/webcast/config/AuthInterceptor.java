package com.example.webcast.config;

import com.example.webcast.common.ApiResponse;
import com.example.webcast.common.ErrorCodes;
import com.example.webcast.common.UserContext;
import com.example.webcast.util.JwtUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

/**
 * REST 接口登录鉴权拦截器。
 * <p>
 * 拦截除 /api/auth/**（登录注册）和 /api/srs/hooks/**（流媒体服务器回调）之外的所有 /api/** 请求。
 * 从请求头 {@code Authorization: Bearer <jwt>} 中取出 JWT 验签，解析出 userId 放入 {@link UserContext}。
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    private final JwtUtil jwtUtil;
    private final ObjectMapper objectMapper;

    public AuthInterceptor(JwtUtil jwtUtil, ObjectMapper objectMapper) {
        this.jwtUtil = jwtUtil;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        // 1. 读取标准 HTTP 鉴权头 Authorization: Bearer <token>
        String auth = request.getHeader("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) {
            // 去掉 "Bearer " 前缀（7 个字符）后取出纯 token 串
            Long userId = jwtUtil.parseUserId(auth.substring(7).trim());
            if (userId != null) {
                // 2. 验签成功：把唯一用户标识绑定到当前请求线程，放行给 Controller
                UserContext.set(userId);
                return true;
            }
        }
        // 3. 未携带 token、格式错误或 token 过期/被篡改：返回 HTTP 401 与统一 JSON 格式
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(objectMapper.writeValueAsString(
                ApiResponse.error(ErrorCodes.UNAUTHORIZED, "未登录或登录已过期")));
        return false;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        // 请求完成（无论 Controller 是否抛异常）后清理 ThreadLocal，避免 Tomcat 线程复用串号
        UserContext.clear();
    }
}
