package com.example.webcast.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.webcast.common.BizException;
import com.example.webcast.common.ErrorCodes;
import com.example.webcast.dto.FollowResp;
import com.example.webcast.dto.FollowUserVo;
import com.example.webcast.entity.Follow;
import com.example.webcast.entity.Room;
import com.example.webcast.entity.User;
import com.example.webcast.mapper.FollowMapper;
import com.example.webcast.mapper.RoomMapper;
import com.example.webcast.mapper.UserMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class FollowService {

    private final FollowMapper followMapper;
    private final UserMapper userMapper;
    private final RoomMapper roomMapper;

    public FollowService(FollowMapper followMapper, UserMapper userMapper, RoomMapper roomMapper) {
        this.followMapper = followMapper;
        this.userMapper = userMapper;
        this.roomMapper = roomMapper;
    }

    public FollowResp follow(Long followerId, Long followeeId) {
        if (followerId.equals(followeeId)) {
            throw new BizException(ErrorCodes.BAD_REQUEST, "不能关注自己");
        }
        if (userMapper.selectById(followeeId) == null) {
            throw new BizException(ErrorCodes.USER_NOT_FOUND, "用户不存在");
        }
        Long count = followMapper.selectCount(new LambdaQueryWrapper<Follow>()
                .eq(Follow::getFollowerId, followerId)
                .eq(Follow::getFolloweeId, followeeId));
        if (count == null || count == 0) {
            Follow f = new Follow();
            f.setFollowerId(followerId);
            f.setFolloweeId(followeeId);
            f.setCreatedAt(LocalDateTime.now());
            followMapper.insert(f);
        }
        return new FollowResp(true, countFollowers(followeeId));
    }

    public FollowResp unfollow(Long followerId, Long followeeId) {
        followMapper.delete(new LambdaQueryWrapper<Follow>()
                .eq(Follow::getFollowerId, followerId)
                .eq(Follow::getFolloweeId, followeeId));
        return new FollowResp(false, countFollowers(followeeId));
    }

    public boolean isFollowing(Long followerId, Long followeeId) {
        if (followerId == null || followeeId == null) {
            return false;
        }
        Long count = followMapper.selectCount(new LambdaQueryWrapper<Follow>()
                .eq(Follow::getFollowerId, followerId)
                .eq(Follow::getFolloweeId, followeeId));
        return count != null && count > 0;
    }

    public long countFollowers(Long followeeId) {
        Long count = followMapper.selectCount(new LambdaQueryWrapper<Follow>()
                .eq(Follow::getFolloweeId, followeeId));
        return count == null ? 0 : count;
    }

    public List<Long> followingIds(Long followerId) {
        return followMapper.selectList(new LambdaQueryWrapper<Follow>()
                        .eq(Follow::getFollowerId, followerId))
                .stream()
                .map(Follow::getFolloweeId)
                .toList();
    }

    public List<FollowUserVo> listFollowing(Long followerId) {
        List<Follow> follows = followMapper.selectList(new LambdaQueryWrapper<Follow>()
                .eq(Follow::getFollowerId, followerId)
                .orderByDesc(Follow::getId));
        if (follows.isEmpty()) {
            return List.of();
        }
        Set<Long> ids = follows.stream().map(Follow::getFolloweeId).collect(Collectors.toSet());
        Map<Long, User> users = userMapper.selectBatchIds(ids).stream()
                .collect(Collectors.toMap(User::getId, Function.identity()));
        List<Room> liveRooms = roomMapper.selectList(new LambdaQueryWrapper<Room>()
                .eq(Room::getStatus, Room.STATUS_LIVE)
                .in(Room::getAnchorId, ids)
                .orderByDesc(Room::getId));
        Map<Long, Long> liveByAnchor = new HashMap<>();
        for (Room r : liveRooms) {
            liveByAnchor.putIfAbsent(r.getAnchorId(), r.getId());
        }
        List<FollowUserVo> out = new ArrayList<>();
        for (Follow f : follows) {
            User u = users.get(f.getFolloweeId());
            if (u == null) {
                continue;
            }
            out.add(new FollowUserVo(u.getId(), u.getNickname(), u.getAvatarUrl(), u.getRole(),
                    liveByAnchor.get(u.getId())));
        }
        return out;
    }
}
