package com.genius.superdrift3d;

import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.backends.android.AndroidApplication;
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration;

public final class MainActivity extends AndroidApplication {
    Runnable onGameFocus;
    private AudioManager manager;
    private AudioFocusRequest request;
    private boolean foreground;
    private static volatile boolean focused;

    static boolean hasAudioFocus() { return focused; }

    private final AudioManager.OnAudioFocusChangeListener listener = change -> {
        if (!foreground) return;
        boolean gain = change == AudioManager.AUDIOFOCUS_GAIN;
        if (gain == focused) return;
        focused = gain;
        if (gain) audio.resume();
        else audio.pause();
        postRunnable(() -> { if (onGameFocus != null) onGameFocus.run(); });
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        manager = getSystemService(AudioManager.class);
        if (Build.VERSION.SDK_INT >= 26) {
            request = new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_GAME).build())
                    .setWillPauseWhenDucked(true)
                    .setOnAudioFocusChangeListener(listener).build();
        }
        AndroidApplicationConfiguration config = new AndroidApplicationConfiguration();
        config.useCompass = false;
        config.useAccelerometer = false;
        config.useImmersiveMode = true;
        config.useWakelock = true;
        config.renderUnderCutout = true;
        config.depth = 24;
        initialize(new DriftGame(), config);
        getInput().setCatchKey(Input.Keys.BACK, true);
    }

    @SuppressWarnings("deprecation")
    @Override protected void onResume() {
        foreground = true;
        int result = Build.VERSION.SDK_INT >= 26
                ? manager.requestAudioFocus(request)
                : manager.requestAudioFocus(listener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN);
        focused = result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
        super.onResume();
        if (!focused) audio.pause();
    }

    @SuppressWarnings("deprecation")
    @Override protected void onPause() {
        foreground = false;
        super.onPause();
        if (Build.VERSION.SDK_INT >= 26) manager.abandonAudioFocusRequest(request);
        else manager.abandonAudioFocus(listener);
        focused = false;
    }
}
