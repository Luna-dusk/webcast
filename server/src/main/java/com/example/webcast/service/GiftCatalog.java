package com.example.webcast.service;

import com.example.webcast.dto.GiftVo;

import java.util.List;

public final class GiftCatalog {

    public record GiftDef(String id, String name, String icon, int price) {
    }

    private static final List<GiftDef> GIFTS = List.of(
            new GiftDef("heart", "爱心", "❤️", 1),
            new GiftDef("beer", "啤酒", "🍺", 2),
            new GiftDef("rose", "玫瑰", "🌹", 5),
            new GiftDef("lollipop", "棒棒糖", "🍭", 10),
            new GiftDef("sunglasses", "墨镜", "🕶️", 66),
            new GiftDef("cake", "蛋糕", "🎂", 199),
            new GiftDef("sportscar", "跑车", "🏎️", 520),
            new GiftDef("rocket", "火箭", "🚀", 1314),
            new GiftDef("crown", "皇冠", "👑", 5200)
    );

    public static List<GiftVo> list() {
        return GIFTS.stream().map(g -> new GiftVo(g.id(), g.name(), g.icon(), g.price())).toList();
    }

    public static GiftDef find(String id) {
        if (id == null) {
            return null;
        }
        return GIFTS.stream().filter(g -> g.id().equals(id)).findFirst().orElse(null);
    }

    private GiftCatalog() {
    }
}
