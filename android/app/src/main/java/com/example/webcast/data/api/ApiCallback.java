package com.example.webcast.data.api;

public interface ApiCallback<T> {
    void onSuccess(T data);

    void onError(int code, String msg);
}
