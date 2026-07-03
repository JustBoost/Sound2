package com.example.intervalsound;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;

public class SoundService extends Service {
    public static final String ACTION_START = "START";
    public static final String ACTION_STOP = "STOP";
    public static final String ACTION_STATUS_CHANGED = "com.example.intervalsound.STATUS_CHANGED";
    private static final String CHANNEL_ID = "interval_sound_channel";
    private static final int NOTIFICATION_ID = 1;
    private Handler handler;
    private Runnable tick;
    private Runnable notificationTicker;
    private long intervalMs = 8 * 60 * 1000L;
    private long nextAt = 0L;
    private SharedPreferences prefs;
    private PowerManager.WakeLock wakeLock;
    private NotificationManager notificationManager;

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
        prefs = getSharedPreferences("settings", MODE_PRIVATE);
        notificationManager = (NotificationManager)getSystemService(NOTIFICATION_SERVICE);
        createChannel();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopAll();
            return START_NOT_STICKY;
        }
        if (intent != null && ACTION_START.equals(intent.getAction())) {
            float minutes = intent.getFloatExtra("intervalMinutes", prefs.getFloat("interval", 8f));
            intervalMs = Math.max(1000L, (long)(minutes * 60_000L));
            prefs.edit().putBoolean("running", true).putBoolean("playing", false).apply();
            startForeground(NOTIFICATION_ID, notification(minutes));
            broadcastStatus();
            scheduleLoop();
            startNotificationTicker(minutes);
        }
        return START_STICKY;
    }

    private void scheduleLoop() {
        if (tick != null) handler.removeCallbacks(tick);
        tick = new Runnable() {
            @Override public void run() {
                playSound();
                nextAt = System.currentTimeMillis() + intervalMs;
                prefs.edit().putLong("nextAt", nextAt).apply();
                broadcastStatus();
                handler.postDelayed(this, intervalMs);
            }
        };
        handler.post(tick);
    }

    private void startNotificationTicker(float minutes) {
        if (notificationTicker != null) handler.removeCallbacks(notificationTicker);
        notificationTicker = new Runnable() {
            @Override public void run() {
                try { notificationManager.notify(NOTIFICATION_ID, notification(minutes)); } catch(Exception ignored) {}
                handler.postDelayed(this, 1000);
            }
        };
        handler.post(notificationTicker);
    }

    private void playSound() {
        acquireWakeLock();
        setPlaying(true);
        vibrateIfNeeded();
        String uriString = prefs.getString("soundUri", null);
        if (uriString != null) playCustom(Uri.parse(uriString)); else playDefaultBeep();
    }

    private void playCustom(Uri uri) {
        try {
            MediaPlayer mp = new MediaPlayer();
            if (Build.VERSION.SDK_INT >= 21) {
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build());
            } else {
                mp.setAudioStreamType(AudioManager.STREAM_MUSIC);
            }
            mp.setDataSource(this, uri);
            mp.setVolume(1f, 1f);
            mp.setOnCompletionListener(player -> { player.release(); setPlaying(false); releaseWakeLock(); });
            mp.setOnErrorListener((player, what, extra) -> { player.release(); setPlaying(false); releaseWakeLock(); return true; });
            mp.prepare();
            mp.start();
            handler.postDelayed(() -> { try { if (mp.isPlaying()) mp.stop(); } catch(Exception ignored) {} try { mp.release(); } catch(Exception ignored) {} setPlaying(false); releaseWakeLock(); }, 30000);
        } catch (Exception e) {
            playDefaultBeep();
        }
    }

    private void playDefaultBeep() {
        new Thread(() -> {
            AudioTrack track = null;
            try {
                final int sampleRate = 44100;
                final int durationSec = 2;
                final int samples = sampleRate * durationSec;
                final double freqHz = 1900.0;
                short[] data = new short[samples];
                for (int i = 0; i < samples; i++) {
                    double fade = 1.0;
                    int fadeSamples = 1764; // 40 ms smooth fade-in/fade-out
                    if (i < fadeSamples) fade = i / (double)fadeSamples;
                    if (i > samples - fadeSamples) fade = (samples - i) / (double)fadeSamples;
                    double sample = Math.sin(2.0 * Math.PI * freqHz * i / sampleRate) * 0.75 * fade;
                    data[i] = (short)(sample * Short.MAX_VALUE);
                }

                if (Build.VERSION.SDK_INT >= 23) {
                    track = new AudioTrack.Builder()
                            .setAudioAttributes(new AudioAttributes.Builder()
                                    .setUsage(AudioAttributes.USAGE_MEDIA)
                                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                                    .build())
                            .setAudioFormat(new AudioFormat.Builder()
                                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                                    .setSampleRate(sampleRate)
                                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                                    .build())
                            .setBufferSizeInBytes(data.length * 2)
                            .setTransferMode(AudioTrack.MODE_STATIC)
                            .build();
                } else {
                    track = new AudioTrack(AudioManager.STREAM_MUSIC, sampleRate, AudioFormat.CHANNEL_OUT_MONO,
                            AudioFormat.ENCODING_PCM_16BIT, data.length * 2, AudioTrack.MODE_STATIC);
                }
                if (Build.VERSION.SDK_INT >= 21) track.setVolume(AudioTrack.getMaxVolume());
                else track.setStereoVolume(1f, 1f);
                track.write(data, 0, data.length);
                track.play();
                Thread.sleep(2300);
            } catch (Exception ignored) {
            } finally {
                try { if (track != null) { track.stop(); track.release(); } } catch(Exception ignored) {}
                handler.post(() -> { setPlaying(false); releaseWakeLock(); });
            }
        }).start();
    }

    private void vibrateIfNeeded() {
        if (!prefs.getBoolean("vibrate", true)) return;
        try {
            Vibrator v = (Vibrator)getSystemService(VIBRATOR_SERVICE);
            if (v == null) return;
            if (Build.VERSION.SDK_INT >= 26) v.vibrate(VibrationEffect.createOneShot(2000, VibrationEffect.DEFAULT_AMPLITUDE));
            else v.vibrate(2000);
        } catch (Exception ignored) {}
    }

    private void setPlaying(boolean playing) {
        prefs.edit().putBoolean("playing", playing).apply();
        broadcastStatus();
        try { notificationManager.notify(NOTIFICATION_ID, notification(prefs.getFloat("interval", 8f))); } catch(Exception ignored) {}
    }

    private void stopAll() {
        if (tick != null) handler.removeCallbacks(tick);
        if (notificationTicker != null) handler.removeCallbacks(notificationTicker);
        prefs.edit().putBoolean("running", false).putBoolean("playing", false).putLong("nextAt", 0L).apply();
        broadcastStatus();
        releaseWakeLock();
        stopForeground(true);
        stopSelf();
    }

    private void broadcastStatus() {
        try { sendBroadcast(new Intent(ACTION_STATUS_CHANGED)); } catch(Exception ignored) {}
    }

    private void acquireWakeLock() {
        try {
            PowerManager pm = (PowerManager)getSystemService(POWER_SERVICE);
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "IntervalSound:playback");
            wakeLock.acquire(60_000L);
        } catch (Exception ignored) {}
    }

    private void releaseWakeLock() {
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Exception ignored) {}
    }

    private Notification notification(float minutes) {
        Intent open = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open, Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE : 0);
        boolean playing = prefs.getBoolean("playing", false);
        long left = Math.max(0, prefs.getLong("nextAt", nextAt) - System.currentTimeMillis());
        String text = playing ? "Сейчас звучит сигнал" : "Работает. Следующий сигнал через " + formatTime(left);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        b.setContentTitle("Interval Sound: работает")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_lock_silent_mode_off)
                .setContentIntent(pi)
                .setOngoing(true);
        return b.build();
    }

    private String formatTime(long ms) {
        long sec = ms / 1000;
        long min = sec / 60;
        long s = sec % 60;
        return String.format(java.util.Locale.US, "%02d:%02d", min, s);
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL_ID, "Interval Sound", NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Постоянное уведомление таймера звукового сигнала");
            notificationManager.createNotificationChannel(ch);
        }
    }

    @Override public void onDestroy() {
        if (tick != null) handler.removeCallbacks(tick);
        if (notificationTicker != null) handler.removeCallbacks(notificationTicker);
        prefs.edit().putBoolean("running", false).putBoolean("playing", false).apply();
        broadcastStatus();
        releaseWakeLock();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
