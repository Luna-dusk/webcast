package com.example.webcast;

import android.app.Application;

import com.example.webcast.data.api.ApiClient;
import com.example.webcast.data.local.TokenStore;

public class App extends Application {

    @Override
    public void onCreate() {
        super.onCreate();
        TokenStore.init(this);
        ApiClient.init();
    }
}
