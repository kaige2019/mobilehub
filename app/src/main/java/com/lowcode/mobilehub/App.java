package com.lowcode.mobilehub;

import android.app.Application;
import android.content.Context;
import android.content.SharedPreferences;

import com.lowcode.mobilehub.util.Prefs;

public class App extends Application {

    private static App instance;

    public static final String PREFS_NAME = "mobilehub_prefs";

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        Prefs.init(this);
    }

    public static App get() {
        return instance;
    }

    public static Context ctx() {
        return instance.getApplicationContext();
    }

    public static SharedPreferences sp() {
        return instance.getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
    }
}