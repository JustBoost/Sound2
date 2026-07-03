package com.example.intervalsound;

import android.Manifest;
import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

public class MainActivity extends Activity {
    private static final int PICK_AUDIO = 1001;
    private EditText intervalEdit;
    private TextView soundLabel;
    private TextView statusText;
    private TextView countdownText;
    private CheckBox vibrateCheck;
    private SharedPreferences prefs;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    private final BroadcastReceiver statusReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            updateStatus();
        }
    };

    private final Runnable statusTicker = new Runnable() {
        @Override public void run() {
            updateStatus();
            uiHandler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("settings", MODE_PRIVATE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 64, 48, 48);
        root.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView title = new TextView(this);
        title.setText("Interval Sound");
        title.setTextSize(26);
        title.setGravity(Gravity.CENTER);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        statusText = new TextView(this);
        statusText.setTextSize(22);
        statusText.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams stp = new LinearLayout.LayoutParams(-1, -2);
        stp.setMargins(0, 32, 0, 8);
        root.addView(statusText, stp);

        countdownText = new TextView(this);
        countdownText.setTextSize(18);
        countdownText.setGravity(Gravity.CENTER);
        root.addView(countdownText, new LinearLayout.LayoutParams(-1, -2));

        TextView hint = new TextView(this);
        hint.setText("Интервал в минутах");
        hint.setTextSize(16);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.setMargins(0, 40, 0, 8);
        root.addView(hint, hp);

        intervalEdit = new EditText(this);
        intervalEdit.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
        intervalEdit.setText(String.valueOf(prefs.getFloat("interval", 8f)));
        intervalEdit.setHint("Например: 8");
        root.addView(intervalEdit, new LinearLayout.LayoutParams(-1, -2));

        vibrateCheck = new CheckBox(this);
        vibrateCheck.setText("Вибрация вместе со звуком");
        vibrateCheck.setChecked(prefs.getBoolean("vibrate", true));
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(-1, -2);
        vp.setMargins(0, 18, 0, 8);
        root.addView(vibrateCheck, vp);

        Button choose = new Button(this);
        choose.setText("Выбрать свой звук");
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-1, -2);
        bp.setMargins(0, 24, 0, 8);
        root.addView(choose, bp);

        soundLabel = new TextView(this);
        updateSoundLabel();
        root.addView(soundLabel, new LinearLayout.LayoutParams(-1, -2));

        Button start = new Button(this);
        start.setText("START");
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, -2);
        sp.setMargins(0, 42, 0, 8);
        root.addView(start, sp);

        Button stop = new Button(this);
        stop.setText("STOP");
        root.addView(stop, new LinearLayout.LayoutParams(-1, -2));

        TextView note = new TextView(this);
        note.setText("Стандартный звук: 2 секунды, высокий монотонный громкий сигнал через ALARM-поток. Для максимальной громкости поставьте громкость будильника на максимум и не закрывайте уведомление приложения.");
        note.setTextSize(13);
        LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(-1, -2);
        np.setMargins(0, 32, 0, 0);
        root.addView(note, np);

        setContentView(root);

        choose.setOnClickListener(v -> pickAudio());
        start.setOnClickListener(v -> startServiceClicked());
        stop.setOnClickListener(v -> {
            Intent i = new Intent(this, SoundService.class);
            i.setAction(SoundService.ACTION_STOP);
            startService(i);
            Toast.makeText(this, "Остановлено", Toast.LENGTH_SHORT).show();
            updateStatus();
        });

        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 5);
        }
        updateStatus();
    }

    @Override protected void onResume() {
        super.onResume();
        IntentFilter filter = new IntentFilter(SoundService.ACTION_STATUS_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(statusReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(statusReceiver, filter);
        uiHandler.post(statusTicker);
    }

    @Override protected void onPause() {
        super.onPause();
        try { unregisterReceiver(statusReceiver); } catch(Exception ignored) {}
        uiHandler.removeCallbacks(statusTicker);
    }

    private void pickAudio() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("audio/*");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        startActivityForResult(i, PICK_AUDIO);
    }

    private void startServiceClicked() {
        float interval;
        try {
            interval = Float.parseFloat(intervalEdit.getText().toString().replace(',', '.'));
        } catch (Exception e) {
            Toast.makeText(this, "Введите интервал в минутах", Toast.LENGTH_SHORT).show();
            return;
        }
        if (interval <= 0) {
            Toast.makeText(this, "Интервал должен быть больше 0", Toast.LENGTH_SHORT).show();
            return;
        }
        prefs.edit().putFloat("interval", interval).putBoolean("vibrate", vibrateCheck.isChecked()).apply();
        Intent i = new Intent(this, SoundService.class);
        i.setAction(SoundService.ACTION_START);
        i.putExtra("intervalMinutes", interval);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        Toast.makeText(this, "Запущено", Toast.LENGTH_SHORT).show();
        updateStatus();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PICK_AUDIO && resultCode == RESULT_OK && data != null && data.getData() != null) {
            Uri uri = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {}
            prefs.edit().putString("soundUri", uri.toString()).apply();
            updateSoundLabel();
        }
    }

    private void updateSoundLabel() {
        String uri = prefs.getString("soundUri", null);
        soundLabel.setText(uri == null ? "Звук: стандартный 2-секундный высокий писк" : "Звук: выбран пользовательский файл");
    }

    private void updateStatus() {
        boolean running = prefs.getBoolean("running", false);
        boolean playing = prefs.getBoolean("playing", false);
        long nextAt = prefs.getLong("nextAt", 0L);
        if (playing) {
            statusText.setText("🔊 Сейчас звучит сигнал");
            countdownText.setText("Сервис работает");
        } else if (running) {
            statusText.setText("🟢 Работает");
            long left = Math.max(0, nextAt - System.currentTimeMillis());
            countdownText.setText("Следующий сигнал через: " + formatTime(left));
        } else {
            statusText.setText("🔴 Остановлено");
            countdownText.setText("Сигнал не запущен");
        }
    }

    private String formatTime(long ms) {
        long sec = ms / 1000;
        long min = sec / 60;
        long s = sec % 60;
        return String.format(java.util.Locale.US, "%02d:%02d", min, s);
    }
}
