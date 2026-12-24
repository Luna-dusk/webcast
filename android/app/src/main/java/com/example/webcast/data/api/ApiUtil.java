package com.example.webcast.data.api;

import com.example.webcast.data.model.ApiResponse;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Retrofit 异步请求统一封装：把 HTTP 响应和业务统一响应体（{code,msg,data}）转换成简单的成功/失败回调。
 * 网络超时（OkHttp connect 5s / read 15s）或断网进入 onFailure，回调 code=-2 与友好错误文案，界面据此提示「网络异常」而不白屏。
 */
public final class ApiUtil {

    public static <T> void enqueue(Call<ApiResponse<T>> call, ApiCallback<T> cb) {
        call.enqueue(new Callback<ApiResponse<T>>() {
            @Override
            public void onResponse(Call<ApiResponse<T>> call, Response<ApiResponse<T>> response) {
                if (response.isSuccessful() && response.body() != null) {
                    ApiResponse<T> body = response.body();
                    // 统一约定：业务 code == 0 代表成功，其余 code 为业务错误码（40301/40402/42901 等）
                    if (body.code == 0) {
                        cb.onSuccess(body.data);
                    } else {
                        cb.onError(body.code, body.msg == null ? "请求失败" : body.msg);
                    }
                } else if (response.code() == 401) {
                    cb.onError(40101, "登录已过期，请重新登录");
                } else {
                    cb.onError(-1, "请求失败（HTTP " + response.code() + "）");
                }
            }

            @Override
            public void onFailure(Call<ApiResponse<T>> call, Throwable t) {
                String reason = t.getMessage() == null ? t.getClass().getSimpleName() : t.getMessage();
                cb.onError(-2, "网络异常：" + reason);
            }
        });
    }

    private ApiUtil() {
    }
}
