package com.example.webcast.data.api;

import com.example.webcast.BuildConfig;
import com.example.webcast.data.local.TokenStore;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/**
 * Retrofit / OkHttp 网络客户端单例工厂。
 * baseUrl 在编译期由 local.properties 中的 API_BASE_URL 注入到 BuildConfig（局域网填电脑局域网 IP）。
 * 通过 OkHttp 拦截器给每个 HTTP 请求自动加上 {@code Authorization: Bearer <token>} 请求头。
 */
public final class ApiClient {

    private static OkHttpClient httpClient;
    private static ApiService apiService;
    private static final Gson GSON = new GsonBuilder().create();

    public static void init() {
        if (apiService != null) {
            return;
        }
        httpClient = new OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS)
                // 鉴权拦截器：所有 HTTP 接口请求统一自动携带登录 JWT，业务代码无需手动拼请求头
                .addInterceptor(chain -> {
                    Request original = chain.request();
                    Request.Builder builder = original.newBuilder();
                    String token = TokenStore.getToken();
                    if (token != null && !token.isEmpty()) {
                        builder.header("Authorization", "Bearer " + token);
                    }
                    return chain.proceed(builder.build());
                })
                .build();

        String baseUrl = BuildConfig.API_BASE_URL;
        if (!baseUrl.endsWith("/")) {
            baseUrl = baseUrl + "/";
        }
        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(httpClient)
                .addConverterFactory(GsonConverterFactory.create(GSON))
                .build();
        apiService = retrofit.create(ApiService.class);
    }

    public static ApiService api() {
        if (apiService == null) {
            init();
        }
        return apiService;
    }

    public static OkHttpClient http() {
        if (httpClient == null) {
            init();
        }
        return httpClient;
    }

    public static Gson gson() {
        return GSON;
    }

    private ApiClient() {
    }
}
