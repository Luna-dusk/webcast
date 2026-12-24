package com.example.webcast.data.local;

import android.content.Context;
import android.content.SharedPreferences;

import com.example.webcast.data.model.User;
import com.google.gson.Gson;

/**
 * 登录态本地持久化存储（基于 SharedPreferences）。
 * 登录/注册成功后保存后端下发的 JWT token 与用户信息 JSON（含 id、nickname、role 等）。
 * App 启动时由 App.onCreate() 调用 {@link #init(Context)} 初始化一次。
 */
public final class TokenStore {

    private static final String PREFS = "webcast_prefs";
    private static final String KEY_TOKEN = "token";
    private static final String KEY_USER = "user";
    private static final Gson GSON = new Gson();

    private static SharedPreferences prefs;

    public static void init(Context context) {
        if (prefs == null) {
            prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        }
    }

    /** 登录或注册成功后保存 token 和用户快照，用于自动登录与后续自动携带鉴权头。 */
    public static void save(String token, User user) {
        prefs.edit()
                .putString(KEY_TOKEN, token)
                .putString(KEY_USER, GSON.toJson(user))
                .apply();
    }

    public static void updateUser(User user) {
        if (prefs != null && user != null) {
            prefs.edit().putString(KEY_USER, GSON.toJson(user)).apply();
        }
    }

    /** 获取本地保存的 JWT；ApiClient 拦截器每次发请求时调用它拼 Authorization 头。 */
    public static String getToken() {
        return prefs == null ? null : prefs.getString(KEY_TOKEN, null);
    }

    public static User getUser() {
        if (prefs == null) {
            return null;
        }
        String json = prefs.getString(KEY_USER, null);
        return json == null ? null : GSON.fromJson(json, User.class);
    }

    /** 本地是否有 token（仅做进入首页的快速预判，真正鉴权以后端接口是否返回 401 为准）。 */
    public static boolean isLoggedIn() {
        return getToken() != null && !getToken().isEmpty();
    }

    /** 退出登录或收到 40101 登录过期时调用，清除本地保存的所有登录态信息。 */
    public static void clear() {
        if (prefs != null) {
            prefs.edit().clear().apply();
        }
    }

    private TokenStore() {
    }
}
