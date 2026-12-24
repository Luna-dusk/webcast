package com.example.webcast.dto;

import com.example.webcast.entity.User;

public record UserVo(Long id, String username, String nickname, String avatarUrl, Integer role, Long diamonds) {

    public static UserVo from(User u) {
        return new UserVo(u.getId(), u.getUsername(), u.getNickname(), u.getAvatarUrl(), u.getRole(), u.getDiamonds());
    }
}
