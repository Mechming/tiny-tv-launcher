package io.github.mechming.tinytv;

import android.app.Application;

public class TinyApp extends Application {
    @Override public void onCreate() {
        super.onCreate();
        ScreenReceiver.start(this);
        KeepWarm.start(this);
    }
}
