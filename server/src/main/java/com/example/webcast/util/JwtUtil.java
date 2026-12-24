package com.example.webcast.util;

import com.example.webcast.config.AppProperties;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;

/**
 * JWT 工具类：负责生成和解析用户登录令牌。
 * <p>
 * JWT 采用 HMAC-SHA 对称加密签名（密钥由配置项 JWT_SECRET 注入）。
 * 签发时把用户唯一 ID 放在 subject（主题）中、角色放在自定义 claim "role" 中，
 * 后续接口请求只需要验签解析即可拿到用户身份，无需在服务端保存 Session，天然无状态、易扩展。
 */
@Component
public class JwtUtil {

    private final SecretKey key;
    private final long expireMillis;

    public JwtUtil(AppProperties props) {
        // HMAC-SHA256/384/512 要求密钥长度足够（JJWT 建议至少 256 bit，即 32 字节以上）
        this.key = Keys.hmacShaKeyFor(props.getJwtSecret().getBytes(StandardCharsets.UTF_8));
        this.expireMillis = props.getJwtExpireHours() * 3600_000L;
    }

    /**
     * 为指定用户签发 JWT 令牌。
     *
     * @param userId 用户唯一标识（数据库 t_user.id），写入 subject
     * @param role   角色（0=观众，1=主播），写入自定义字段 role
     * @return 形如 header.payload.signature 的 JWT 字符串
     */
    public String generate(Long userId, Integer role) {
        Date now = new Date();
        return Jwts.builder()
                .subject(String.valueOf(userId))          // 核心：唯一用户标识 userId
                .claim("role", role)                      // 附带角色，便于排查或前端展示
                .issuedAt(now)                            // 签发时间（JWT 标准字段 iat）
                .expiration(new Date(now.getTime() + expireMillis)) // 过期时间（exp），默认 7 天
                .signWith(key)                            // 使用 HMAC 密钥签名，防篡改
                .compact();
    }

    /**
     * @return userId, or null when the token is missing, invalid or expired.
     */
    public Long parseUserId(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        try {
            // parseSignedClaims 会同时验证签名是否被篡改以及是否超过 exp 有效期，任一不满足抛异常
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            return Long.parseLong(claims.getSubject());
        } catch (Exception e) {
            return null;
        }
    }
}
