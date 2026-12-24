package com.example.webcast.controller;

import com.example.webcast.common.ApiResponse;
import com.example.webcast.common.UserContext;
import com.example.webcast.dto.GiftSendReq;
import com.example.webcast.dto.GiftSendResp;
import com.example.webcast.dto.GiftVo;
import com.example.webcast.service.GiftCatalog;
import com.example.webcast.service.GiftService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api")
public class GiftController {

    private final GiftService giftService;

    public GiftController(GiftService giftService) {
        this.giftService = giftService;
    }

    @GetMapping("/gifts")
    public ApiResponse<List<GiftVo>> gifts() {
        return ApiResponse.ok(GiftCatalog.list());
    }

    @PostMapping("/rooms/{id}/gifts")
    public ApiResponse<GiftSendResp> send(@PathVariable Long id, @Valid @RequestBody GiftSendReq req) {
        return ApiResponse.ok(giftService.sendGift(id, UserContext.get(), req));
    }
}
