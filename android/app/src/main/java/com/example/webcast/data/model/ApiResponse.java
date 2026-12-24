package com.example.webcast.data.model;

public class ApiResponse<T> {
    public int code;
    public String msg;
    public T data;

    public boolean isOk() {
        return code == 0;
    }
}
