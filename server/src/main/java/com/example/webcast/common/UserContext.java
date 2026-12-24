package com.example.webcast.common;

/**
 * 当前登录用户上下文（基于 ThreadLocal 实现）。
 * <p>
 * Tomcat 处理每个 HTTP 请求时使用独立的线程，因此用 ThreadLocal 保存当前请求对应的 userId，
 * 既能让任意 Service 层代码方便地通过 {@link #get()} 获取当前用户，
 * 又不需要在每个方法参数列表里层层传递 userId。
 * <p>
 * 注意：Tomcat 使用线程池复用线程，必须在请求结束（拦截器 afterCompletion）时调用 {@link #clear()}，
 * 否则上一个用户的 userId 可能残留在线程里导致「串号」。
 */
public final class UserContext {

    private static final ThreadLocal<Long> USER_ID = new ThreadLocal<>();

    /** 鉴权通过后，在请求进入 Controller 前把解析出的 userId 绑定到当前线程。 */
    public static void set(Long userId) {
        USER_ID.set(userId);
    }

    /** 在 Service 层获取当前请求用户 ID（未经鉴权的路径返回 null）。 */
    public static Long get() {
        return USER_ID.get();
    }

    /** 请求处理完毕后清除当前线程上的 userId，防止线程池复用导致的数据污染。 */
    public static void clear() {
        USER_ID.remove();
    }

    private UserContext() {
    }
}
