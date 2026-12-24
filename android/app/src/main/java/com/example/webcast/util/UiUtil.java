package com.example.webcast.util;

import android.content.Context;
import android.widget.Toast;

public final class UiUtil {

    public static void toast(Context context, String msg) {
        Toast.makeText(context.getApplicationContext(), msg, Toast.LENGTH_SHORT).show();
    }

    private UiUtil() {
    }
}
