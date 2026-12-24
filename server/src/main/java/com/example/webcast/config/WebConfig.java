package com.example.webcast.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web MVC 配置：注册全局 JWT 登录拦截器，并提供 BCrypt 密码编码器 Bean。
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    private final AuthInterceptor authInterceptor;

    public WebConfig(AuthInterceptor authInterceptor) {
        this.authInterceptor = authInterceptor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 拦截所有 /api/** 业务接口，只放行两类：
        // 1) /api/auth/**：登录/注册接口本身（调用时还没有 token）；
        // 2) /api/srs/hooks/**：SRS 流媒体服务器的内部回调（由 SRS 主动发起，不走用户登录态，
        //    推流安全性由回调内部校验 pushToken 保证）。
        registry.addInterceptor(authInterceptor)
                .addPathPatterns("/api/**")
                .excludePathPatterns("/api/auth/**", "/api/srs/hooks/**");
    }

    /** BCrypt 密码编码器：自带随机盐 + 自适应慢哈希，防止彩虹表和暴力破解。 */
    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
