package com.example.webcast.media;

import android.os.Handler;
import android.os.Looper;

import com.example.webcast.BuildConfig;

import java.net.URI;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * 电脑摄像头推流助手客户端（配合 deploy/host_pusher_agent.py 使用）。
 *
 * 仅在模拟器开播时使用：模拟器透传 USB 摄像头只有 ~3fps，而宿主机 ffmpeg 直推可稳定 15fps，
 * 观众延迟可降到 1~2 秒。真机开播不调用本类（直接用设备摄像头 RootEncoder 推流）。
 */
public class HostCameraAgent {

    public interface Callback {
        void onSuccess();

        void onError(String message);
    }

    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private final OkHttpClient client = new OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .build();
    private final Handler main = new Handler(Looper.getMainLooper());

    private String baseUrl() {
        // 通过 adb reverse tcp:18999 tcp:18999 映射到电脑本机 18999，避免 Android 10+ 模拟器走外部 IP 时的路由差异
        return "http://127.0.0.1:18999/";
    }

    /** 调用宿主机助手的 POST /start 接口，让电脑 ffmpeg 开始采集摄像头推 RTMP 到 pushUrl。 */
    public void start(String pushUrl, Callback cb) {
        String body = "{\"pushUrl\":\"" + pushUrl.replace("\"", "") + "\"}";
        Request req = new Request.Builder()
                .url(baseUrl() + "start")
                .post(RequestBody.create(body, JSON))
                .build();
        client.newCall(req).enqueue(new okhttp3.Callback() {
            @Override
            public void onFailure(Call call, java.io.IOException e) {
                main.post(() -> cb.onError("电脑摄像头助手未运行：" + e.getMessage()));
            }

            @Override
            public void onResponse(Call call, Response response) {
                boolean ok = response.code() == 200;
                String msg = "";
                try (response) {
                    String s = response.body() != null ? response.body().string() : "";
                    msg = s;
                    ok = ok && s.contains("\"code\":0") || s.contains("\"code\": 0");
                } catch (Exception ignored) {
                }
                final boolean success = ok;
                final String detail = msg;
                main.post(() -> {
                    if (success) {
                        cb.onSuccess();
                    } else {
                        cb.onError("启动电脑推流失败：" + detail);
                    }
                });
            }
        });
    }

    /** 调用宿主机助手的 POST /stop 接口，停止电脑上的 ffmpeg 推流进程（异步发送，best effort）。 */
    public void stop() {
        Request req = new Request.Builder()
                .url(baseUrl() + "stop")
                .post(RequestBody.create("{}", JSON))
                .build();
        client.newCall(req).enqueue(new okhttp3.Callback() {
            @Override
            public void onFailure(Call call, java.io.IOException e) {
                // best effort
            }

            @Override
            public void onResponse(Call call, Response response) {
                response.close();
            }
        });
    }

    /**
     * 判断当前运行环境是否为 Android 模拟器（通过系统指纹、型号、硬件平台关键字识别）。
     * 模拟器走「电脑摄像头 ffmpeg 直推」模式；真机开播走 App 内 RootEncoder 直接采集手机摄像头。
     */
    public static boolean isEmulator() {
        String fp = android.os.Build.FINGERPRINT;
        String model = android.os.Build.MODEL;
        String hardware = android.os.Build.HARDWARE;
        String product = android.os.Build.PRODUCT;
        return fp.startsWith("generic")
                || fp.contains("emulator")
                || fp.contains("sdk_")
                || model.contains("sdk_")
                || model.contains("Emulator")
                || model.contains("Android SDK built for")
                || hardware.contains("goldfish")
                || hardware.contains("ranchu")
                || product.contains("sdk_phone");
    }
}
