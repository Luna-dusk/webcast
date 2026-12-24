package com.example.webcast.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.example.webcast.common.BizException;
import com.example.webcast.common.ErrorCodes;
import com.example.webcast.dto.GiftEventVo;
import com.example.webcast.dto.GiftSendReq;
import com.example.webcast.dto.GiftSendResp;
import com.example.webcast.entity.GiftRecord;
import com.example.webcast.entity.Room;
import com.example.webcast.entity.User;
import com.example.webcast.mapper.GiftRecordMapper;
import com.example.webcast.mapper.RoomMapper;
import com.example.webcast.mapper.UserMapper;
import com.example.webcast.ws.LiveWsHandler;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.ZoneId;

@Service
public class GiftService {

    private final UserMapper userMapper;
    private final RoomMapper roomMapper;
    private final GiftRecordMapper giftRecordMapper;
    private final LiveWsHandler liveWsHandler;

    public GiftService(UserMapper userMapper, RoomMapper roomMapper,
                       GiftRecordMapper giftRecordMapper, LiveWsHandler liveWsHandler) {
        this.userMapper = userMapper;
        this.roomMapper = roomMapper;
        this.giftRecordMapper = giftRecordMapper;
        this.liveWsHandler = liveWsHandler;
    }

    public GiftSendResp sendGift(Long roomId, Long userId, GiftSendReq req) {
        GiftCatalog.GiftDef def = GiftCatalog.find(req.giftId());
        if (def == null) {
            throw new BizException(ErrorCodes.BAD_REQUEST, "礼物不存在");
        }
        int count = req.count() == null ? 1 : req.count();
        if (count < 1 || count > 99) {
            throw new BizException(ErrorCodes.BAD_REQUEST, "礼物数量不合法");
        }
        Room room = roomMapper.selectById(roomId);
        if (room == null) {
            throw new BizException(ErrorCodes.ROOM_NOT_FOUND, "房间不存在");
        }
        if (room.getStatus() == null || room.getStatus() != Room.STATUS_LIVE) {
            throw new BizException(ErrorCodes.ROOM_ENDED, "直播已结束");
        }
        User sender = userMapper.selectById(userId);
        if (sender == null) {
            throw new BizException(ErrorCodes.USER_NOT_FOUND, "用户不存在");
        }
        long total = (long) def.price() * count;
        int rows = userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .ge(User::getDiamonds, total)
                .setSql("diamonds = diamonds - " + total));
        if (rows == 0) {
            throw new BizException(ErrorCodes.INSUFFICIENT_BALANCE, "钻石余额不足");
        }

        GiftRecord rec = new GiftRecord();
        rec.setRoomId(roomId);
        rec.setSenderId(userId);
        rec.setSenderNickname(sender.getNickname());
        rec.setGiftId(def.id());
        rec.setGiftName(def.name());
        rec.setGiftIcon(def.icon());
        rec.setPrice(def.price());
        rec.setCount(count);
        rec.setCreatedAt(LocalDateTime.now());
        giftRecordMapper.insert(rec);

        User updated = userMapper.selectById(userId);
        long balance = updated == null || updated.getDiamonds() == null ? 0 : updated.getDiamonds();
        GiftEventVo event = new GiftEventVo(
                rec.getId(), roomId, userId, sender.getNickname(),
                def.id(), def.name(), def.icon(), def.price(), count,
                rec.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
        liveWsHandler.broadcastGift(event);
        return new GiftSendResp(balance);
    }
}
