package io.github.mechming.tinytv;

import android.app.Application;
import android.util.Log;

public class TinyApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        Log.i(Home.TAG, Home.about(this));
        ScreenReceiver.start(this);
        KeepWarm.start(this);
    }
}
