package com.example.webcast.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private String jwtSecret;
    private long jwtExpireHours = 168;
    private String mediaHost = "127.0.0.1";
    private int srsRtmpPort = 1935;
    private int srsHttpPort = 8080;
    private String srsApi = "http://127.0.0.1:1985";
    private int unpublishGraceSeconds = 10;
    private int roomCreateTimeoutMinutes = 30;

    public String getJwtSecret() {
        return jwtSecret;
    }

    public void setJwtSecret(String jwtSecret) {
        this.jwtSecret = jwtSecret;
    }

    public long getJwtExpireHours() {
        return jwtExpireHours;
    }

    public void setJwtExpireHours(long jwtExpireHours) {
        this.jwtExpireHours = jwtExpireHours;
    }

    public String getMediaHost() {
        return mediaHost;
    }

    public void setMediaHost(String mediaHost) {
        this.mediaHost = mediaHost;
    }

    public int getSrsRtmpPort() {
        return srsRtmpPort;
    }

    public void setSrsRtmpPort(int srsRtmpPort) {
        this.srsRtmpPort = srsRtmpPort;
    }

    public int getSrsHttpPort() {
        return srsHttpPort;
    }

    public void setSrsHttpPort(int srsHttpPort) {
        this.srsHttpPort = srsHttpPort;
    }

    public String getSrsApi() {
        return srsApi;
    }

    public void setSrsApi(String srsApi) {
        this.srsApi = srsApi;
    }

    public int getUnpublishGraceSeconds() {
        return unpublishGraceSeconds;
    }

    public void setUnpublishGraceSeconds(int unpublishGraceSeconds) {
        this.unpublishGraceSeconds = unpublishGraceSeconds;
    }

    public int getRoomCreateTimeoutMinutes() {
        return roomCreateTimeoutMinutes;
    }

    public void setRoomCreateTimeoutMinutes(int roomCreateTimeoutMinutes) {
        this.roomCreateTimeoutMinutes = roomCreateTimeoutMinutes;
    }
}
