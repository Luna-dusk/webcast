package com.example.webcast.util;

import com.example.webcast.config.AppProperties;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class JwtUtilTest {

    private JwtUtil newJwtUtil() {
        AppProperties props = new AppProperties();
        props.setJwtSecret("unit-test-secret-at-least-32-bytes-long");
        props.setJwtExpireHours(1);
        return new JwtUtil(props);
    }

    @Test
    void generateAndParse() {
        JwtUtil jwtUtil = newJwtUtil();
        String token = jwtUtil.generate(42L, 1);
        assertNotNull(token);
        assertEquals(42L, jwtUtil.parseUserId(token));
    }

    @Test
    void invalidTokenReturnsNull() {
        JwtUtil jwtUtil = newJwtUtil();
        assertNull(jwtUtil.parseUserId("not-a-token"));
        assertNull(jwtUtil.parseUserId(null));
        assertNull(jwtUtil.parseUserId(""));
    }

    @Test
    void tokenFromAnotherSecretIsRejected() {
        AppProperties otherProps = new AppProperties();
        otherProps.setJwtSecret("another-secret-that-is-also-32-bytes!!");
        otherProps.setJwtExpireHours(1);
        String token = new JwtUtil(otherProps).generate(7L, 0);
        assertNull(newJwtUtil().parseUserId(token));
    }
}
