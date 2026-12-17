package com.genius.superdrift3d;

import android.app.AlertDialog;
import android.text.InputType;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.media.AudioAttributes;
import android.media.AudioFocusRequest;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.hardware.display.DisplayManager;
import android.view.Choreographer;
import android.view.Display;
import android.view.WindowManager;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.backends.android.AndroidApplication;
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration;

public final class MainActivity extends AndroidApplication {
    Runnable onGameFocus;
    private AudioManager manager;
    private AudioFocusRequest request;
    private boolean foreground;
    private static volatile boolean focused;
    private int targetFps=60;
    private AlertDialog nameDialog;

    void editRacerName(ScoreSync scores) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || nameDialog != null) return;
            AlertDialog.Builder builder = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert);
            EditText field = new EditText(builder.getContext());
            field.setSingleLine();
            field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            field.setImeOptions(EditorInfo.IME_ACTION_DONE | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
            field.setHint("Racer name");
            field.setText(scores.name);
            field.selectAll();
            int pad = (int)(24 * getResources().getDisplayMetrics().density);
            FrameLayout container = new FrameLayout(builder.getContext());
            container.setPadding(pad, 0, pad, 0);
            container.addView(field, FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
            AlertDialog dialog = builder
                    .setTitle("Global leaderboard name")
                    .setMessage("Choose a public nickname of 2–20 characters. Use A–Z, a–z or 0–9 with spaces, _ or - in between.")
                    .setView(container)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton("Save", null).create();
            nameDialog = dialog;
            dialog.setOnDismissListener(d -> nameDialog = null);
            dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            dialog.show();
            field.requestFocus();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                String name = field.getText().toString().trim();
                if (!ScoreSync.validName(name)) {
                    dialog.setTitle("Check your racer name");
                    field.requestFocus();
                    return;
                }
                scores.setName(name);
                dialog.dismiss();
            });
            field.setOnEditorActionListener((v, action, event) -> {
                if (action != EditorInfo.IME_ACTION_DONE) return false;
                return dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            });
        });
    }

    @Override protected void onDestroy() {
        if (nameDialog != null) nameDialog.dismiss();
        super.onDestroy();
    }
    private final FramePacer pacer=new FramePacer();
    private final Choreographer.FrameCallback frames=new Choreographer.FrameCallback() {
        @Override public void doFrame(long time) {
            if (!foreground || graphics.isContinuousRendering()) return;
            if (pacer.due(time,targetFps)) graphics.requestRendering();
            Choreographer.getInstance().postFrameCallback(this);
        }
    };
    private final DisplayManager.DisplayListener displays=new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) {}
        @Override public void onDisplayRemoved(int id) {}
        @Override public void onDisplayChanged(int id) { updatePacing(); }
    };

    void requestFps(int fps) {
        runOnUiThread(() -> {
            targetFps=fps;
            WindowManager.LayoutParams params=getWindow().getAttributes();
            params.preferredRefreshRate=fps;
            getWindow().setAttributes(params);
            updatePacing();
        });
    }

    // Let GLSurfaceView follow vsync unless the display runs faster than the
    // selected rate. Android may retain a higher mode after a window request.
    private void updatePacing() {
        Choreographer clock=Choreographer.getInstance();
        clock.removeFrameCallback(frames);
        Display display=graphics.getView().getDisplay();
        boolean limit=foreground && display!=null && display.getRefreshRate()>targetFps+1;
        graphics.setContinuousRendering(!limit);
        if (limit) {
            pacer.reset();
            clock.postFrameCallback(frames);
        }
    }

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
        getSystemService(DisplayManager.class).registerDisplayListener(displays,null);
        updatePacing();
        if (!focused) audio.pause();
    }

    @SuppressWarnings("deprecation")
    @Override protected void onPause() {
        foreground = false;
        getSystemService(DisplayManager.class).unregisterDisplayListener(displays);
        Choreographer.getInstance().removeFrameCallback(frames);
        super.onPause();
        if (Build.VERSION.SDK_INT >= 26) manager.abandonAudioFocusRequest(request);
        else manager.abandonAudioFocus(listener);
        focused = false;
    }
}
