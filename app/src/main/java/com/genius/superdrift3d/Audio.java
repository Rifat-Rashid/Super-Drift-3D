package com.genius.superdrift3d;

import android.content.res.AssetFileDescriptor;
import android.content.res.AssetManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioTrack;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaPlayer;
import android.os.SystemClock;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.audio.Sound;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.HashMap;

/** Game-specific channels from Sound3D, SoundDynamic and MP3Player. All controls run on the render thread. */
final class Audio {
    private static final String[] SONGS = {"sugar", "rainbow", "pleasures", "eb01"};
    private final HashMap<String, Sound> effects = new HashMap<>();
    private final MainActivity activity = (MainActivity) Gdx.app;
    private final Motor player = new Motor(), rival = new Motor();
    // libGDX 1.14.2 keeps disposed AndroidMusic instances in its lifecycle list.
    // Own the single streaming player here, alongside our focus and pause handling.
    private MediaPlayer song;
    private int index, plays;
    private float volume = .75f;
    private float fadeStart;
    private boolean paused;
    private long countdownVoice=-1;
    boolean musicOn = true, soundOn = true;

    Audio() {
        for (String name : new String[]{"coin", "powerup01", "startup", "s321b", "checkpoint",
                "drift1", "drift2", "donuts"}) {
            effects.put(name, Gdx.audio.newSound(Gdx.files.internal(path(name))));
        }
        activity.onGameFocus = () -> {
            if (!MainActivity.hasAudioFocus()) stopCars();
            syncMusic();
        };
        // Decode only the two short looping samples. No MediaCodec work in a race.
        AssetManager files = activity.getAssets();
        new Thread(() -> {
            try {
                // DefineSound seek and sample count in 44.1 kHz source frames.
                motorData = decode(files, "engineSound2", 1677, 83001, 1);
                skidData = decode(files, "skid2", 1685, 89930, 2);
                Gdx.app.log("SuperDrift", "Car loops ready");
            } catch (IOException | RuntimeException ex) {
                Gdx.app.error("SuperDrift", "Unable to prepare the car loops", ex);
            }
        }, "Drift samples").start();
    }

    private static String path(String name) { return "audio/" + name + ".mp3"; }

    private void releaseSong() {
        if (song == null) return;
        song.setOnCompletionListener(null);
        song.release();
        song = null;
    }

    void music(String name) {
        releaseSong();
        if (name == null) return;
        for (int i = 0; i < SONGS.length; i++) if (name.equals(SONGS[i])) index = i;
        try (AssetFileDescriptor fd = activity.getAssets().openFd(path(name))) {
            song = new MediaPlayer();
            song.setAudioAttributes(new AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_GAME)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build());
            song.setDataSource(fd);
            song.prepare();
        } catch (IOException | RuntimeException ex) {
            releaseSong();
            Gdx.app.error("SuperDrift", "Unable to load music " + name, ex);
            return;
        }
        song.setVolume(volume, volume);
        plays = 6; // Flash Sound.play(0, 5) repeats five times after the initial play.
        song.setOnCompletionListener(finished -> activity.postRunnable(() -> {
            if (song == finished && --plays > 0) syncMusic();
        }));
        syncMusic();
    }

    private void syncMusic() {
        if (song == null) return;
        if (musicOn && plays > 0 && !paused && MainActivity.hasAudioFocus()) {
            if (!song.isPlaying()) song.start();
        } else if (song.isPlaying()) {
            song.pause();
        }
    }

    void next() { music(SONGS[(index + 1) % SONGS.length]); }
    void volume(float value) {
        volume = Math.max(0, Math.min(1, value));
        if (song != null) song.setVolume(volume, volume);
    }
    void changeVolume(float delta) { volume(volume + delta); }
    void beginFade() { fadeStart=volume; }
    // MP3Player.fade changes the channel's transform every 33.3 ms.
    static float fadedGain(float start,float seconds) {
        return Math.max(0,start-.02f*(int)(seconds/.0333f));
    }
    boolean fadeComplete(float seconds) {
        if(seconds<.0333f) return false;
        float gain=fadedGain(fadeStart,seconds);
        if(song!=null) song.setVolume(gain, gain);
        return gain<.1f;
    }
    void toggleMusic() { musicOn = !musicOn; syncMusic(); }
    void toggleSound() {
        soundOn = !soundOn;
        if (!soundOn) {
            countdownVoice=-1;
            stopCars();
            for (Sound fx : effects.values()) fx.stop();
        }
    }

    void play(String name) {
        if (!soundOn || paused || !MainActivity.hasAudioFocus()) return;
        Sound fx = effects.get(name);
        if (fx == null) return;
        fx.stop(); // Re-trigger only this channel. Other voices continue.
        if ("s321b".equals(name)) countdownVoice=fx.play(.75f);
        else fx.play(.95f);
    }

    void pauseCountdown(boolean hold) {
        if (countdownVoice<0) return;
        Sound voice=effects.get("s321b");
        if (hold) voice.pause(countdownVoice);
        else if (MainActivity.hasAudioFocus()) voice.resume(countdownVoice);
    }

    void stop(String name) {
        if ("s321b".equals(name)) countdownVoice=-1;
        Sound fx = effects.get(name);
        if (fx != null) fx.stop();
    }

    // Preserve one-shots even when multiple physics ticks share a frame.
    void events(Race r) {
        if (r.checkpoint) play("checkpoint");
        if (r.amazingDrift) play("drift2");
        else if (r.greatDrift) play("drift1");
        if (r.donuts) play("donuts");
    }

    void drive(Race r, float cameraDistance) {
        if (!soundOn || paused || !MainActivity.hasAudioFocus()) {
            stopCars();
            return;
        }
        player.update(r.player, cameraDistance);
        if (r.cpu == null) rival.stop();
        else {
            float x = r.player.x - r.cpu.x, y = r.player.y - r.cpu.y, z = r.player.z - r.cpu.z;
            rival.update(r.cpu, (float) Math.sqrt(x*x + y*y + z*z));
        }
    }

    void stopCars() { player.stop(); rival.stop(); }
    void pause() { paused = true; stopCars(); syncMusic(); }
    void resume() { paused = false; syncMusic(); }
    void dispose() {
        activity.onGameFocus = null;
        releaseSong();
        for (Sound fx : effects.values()) fx.dispose();
        player.release();
        rival.release();
    }

    // Android SoundPool cannot reproduce the 0.1x idle pitch or trim MP3 padding.
    // Each car instead has two small in-memory Android loops with independent cursors.
    private volatile byte[] motorData, skidData;
    private final class Motor {
        AudioTrack engine, skid;
        boolean revving, sliding;
        int rate;
        float gain=-1;

        void update(Race.Car car, float distance) {
            if (distance < 5000 && motorData != null) {
                if (engine == null) engine = track(motorData, 1, -1);
                float volume=.65f * (1 - distance / 5000f);
                int hz=Math.round(44100 * (.1f + 1.5f * car.rpm / 7700f));
                if (gain!=volume) engine.setVolume(gain=volume);
                if (rate!=hz) engine.setPlaybackRate(rate=hz);
                if (!revving) {
                    engine.play();
                    revving = true;
                }
            } else if (revving) {
                engine.pause();
                revving = false;
            }
            if (car.rearSkid && !sliding && skidData != null) {
                if (skid == null) skid = track(skidData, 2, 20);
                skid.setVolume(.25f);
                skid.play();
                sliding = true;
            } else if (!car.rearSkid) {
                stopSkid();
            }
        }

        void stopSkid() {
            if (!sliding) return;
            skid.stop();
            skid.reloadStaticData();
            sliding = false;
        }

        void stop() {
            if (revving) engine.pause();
            revving = false;
            stopSkid();
        }

        void release() {
            if (engine != null) engine.release();
            if (skid != null) skid.release();
        }
    }

    private static AudioTrack track(byte[] data, int channels, int loops) {
        AudioTrack track = new AudioTrack.Builder()
                .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).build())
                .setAudioFormat(new AudioFormat.Builder().setSampleRate(44100)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(channels == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO)
                        .build())
                .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(data.length).build();
        track.write(data, 0, data.length);
        track.setLoopPoints(0, data.length / (2 * channels), loops);
        return track;
    }

    private static byte[] decode(AssetManager files, String name, int skipFrames, int frames,
                                 int channels) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try (AssetFileDescriptor fd = files.openFd(path(name))) {
            extractor.setDataSource(fd);
            extractor.selectTrack(0);
            MediaFormat format = extractor.getTrackFormat(0);
            codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
            codec.configure(format, null, null, 0);
            codec.start();
            byte[] data = new byte[frames * channels * 2];
            int skip = skipFrames * channels * 2, written = 0;
            MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
            boolean end = false;
            // A slow device can take more than five seconds in total. Only time
            // out when the codec stops delivering PCM, including the seek prefix.
            long lastOutput = SystemClock.uptimeMillis();
            while (written < data.length) {
                if (!end) {
                    int in = codec.dequeueInputBuffer(2000);
                    if (in >= 0) {
                        int size = extractor.readSampleData(codec.getInputBuffer(in), 0);
                        end = size < 0;
                        codec.queueInputBuffer(in, 0, end ? 0 : size, end ? 0 : extractor.getSampleTime(),
                                end ? MediaCodec.BUFFER_FLAG_END_OF_STREAM : 0);
                        if (!end) extractor.advance();
                    }
                }
                int out = codec.dequeueOutputBuffer(info, 2000);
                if (out < 0) {
                    if (SystemClock.uptimeMillis() - lastOutput > 5000) break;
                    continue;
                }
                if (info.size > 0) {
                    lastOutput = SystemClock.uptimeMillis();
                    ByteBuffer pcm = codec.getOutputBuffer(out);
                    int drop = Math.min(info.size, skip);
                    skip -= drop;
                    int count = Math.min(info.size - drop, data.length - written);
                    pcm.position(info.offset + drop);
                    pcm.get(data, written, count);
                    written += count;
                }
                codec.releaseOutputBuffer(out, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
            if (written != data.length) throw new IOException(name + " PCM bytes " + written);
            return data;
        } finally {
            if (codec != null) codec.release();
            extractor.release();
        }
    }
}
