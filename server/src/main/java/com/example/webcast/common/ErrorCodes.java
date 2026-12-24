package com.example.webcast.common;

public final class ErrorCodes {

    public static final int OK = 0;
    public static final int BAD_REQUEST = 40001;
    public static final int INSUFFICIENT_BALANCE = 40002;
    public static final int UNAUTHORIZED = 40101;
    public static final int FORBIDDEN = 40301;
    public static final int USER_NOT_FOUND = 40401;
    public static final int ROOM_NOT_FOUND = 40402;
    public static final int ROOM_ENDED = 40901;
    public static final int TOO_MANY_REQUESTS = 42901;
    public static final int SERVER_ERROR = 50000;

    private ErrorCodes() {
    }
}
