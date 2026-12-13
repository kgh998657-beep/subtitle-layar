package id.subtitle.layar;

import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

/** Membaca suara yang diputar HP, mengenalinya, lalu menampilkan terjemahan di atas layar. */
public class CaptureService extends Service {
    private static final int RATE = 16000;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MediaProjection projection;
    private Translator translator;
    private Thread worker;
    private volatile boolean running;
    private LinearLayout overlay;
    private TextView caption;
    private boolean partialBusy;
    private int sentence;

    @Override public IBinder onBind(Intent intent) { return null; }

    @SuppressWarnings("deprecation")
    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || "stop".equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        startForeground(1, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
        try {
            Language lang = Language.valueOf(intent.getStringExtra("language"));
            MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
            projection = manager.getMediaProjection(
                    intent.getIntExtra("result", 0), intent.getParcelableExtra("data"));
            projection.registerCallback(new MediaProjection.Callback() {
                @Override public void onStop() { stopSelf(); }
            }, main);
            translator = Translation.getClient(new TranslatorOptions.Builder()
                    .setSourceLanguage(lang.code)
                    .setTargetLanguage(TranslateLanguage.INDONESIAN)
                    .build());
            showOverlay();
            running = true;
            worker = new Thread(() -> listen(lang));
            worker.start();
        } catch (Exception e) {
            android.widget.Toast.makeText(this, "Gagal mulai: " + e.getMessage(), android.widget.Toast.LENGTH_LONG).show();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    @SuppressLint("MissingPermission")
    private void listen(Language lang) {
        AudioRecord record = null;
        try (Model model = new Model(Models.dir(this, lang).getAbsolutePath());
             Recognizer recognizer = new Recognizer(model, RATE)) {
            record = new AudioRecord.Builder()
                    .setAudioPlaybackCaptureConfig(new AudioPlaybackCaptureConfiguration.Builder(projection)
                            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                            .addMatchingUsage(AudioAttributes.USAGE_GAME)
                            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                            .build())
                    .setBufferSizeInBytes(RATE * 4)
                    .build();
            record.startRecording();
            main.post(() -> show("Mendengarkan… putar videonya"));

            short[] buffer = new short[RATE / 5];
            int silent = 0;
            String lastPartial = "";
            while (running) {
                int n = record.read(buffer, 0, buffer.length);
                if (n < 0) throw new IllegalStateException("Perekaman berhenti (" + n + ")");
                boolean sound = false;
                for (int i = 0; i < n && !sound; i++) sound = buffer[i] != 0;
                silent = sound ? 0 : silent + n;
                if (silent >= RATE * 10) {
                    silent = 0;
                    main.post(() -> show("Tidak ada suara masuk. Putar video. Jika tetap begini, aplikasi video itu melarang suaranya diambil."));
                }
                if (recognizer.acceptWaveForm(buffer, n)) {
                    String text = lang.clean(new JSONObject(recognizer.getResult()).optString("text"));
                    lastPartial = "";
                    if (!text.isEmpty()) main.post(() -> translate(text, true));
                } else {
                    String text = lang.clean(new JSONObject(recognizer.getPartialResult()).optString("partial"));
                    if (!text.isEmpty() && !text.equals(lastPartial)) {
                        lastPartial = text;
                        main.post(() -> translate(text, false));
                    }
                }
            }
        } catch (Exception e) {
            main.post(() -> show("Kesalahan: " + e.getMessage()));
        } finally {
            if (record != null) record.release();
        }
    }

    private void translate(String text, boolean isFinal) {
        if (!running) return;
        if (isFinal) sentence++;
        else if (partialBusy) return;
        else partialBusy = true;
        int at = sentence;
        translator.translate(text.length() > 200 ? text.substring(text.length() - 200) : text)
                .addOnSuccessListener(result -> {
                    if (running && at == sentence) show(result);
                })
                .addOnCompleteListener(task -> {
                    if (!isFinal) partialBusy = false;
                });
    }

    private void show(String text) {
        if (caption != null) caption.setText(text);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void showOverlay() {
        float d = getResources().getDisplayMetrics().density;
        overlay = new LinearLayout(this);
        overlay.setBackgroundColor(Color.argb(200, 0, 0, 0));
        overlay.setPadding((int) (10 * d), (int) (6 * d), (int) (4 * d), (int) (6 * d));

        caption = new TextView(this);
        caption.setTextColor(Color.WHITE);
        caption.setTextSize(18);
        caption.setMaxLines(4);
        caption.setText("Menyiapkan…");
        overlay.addView(caption, new LinearLayout.LayoutParams(0, -2, 1));

        TextView close = new TextView(this);
        close.setText("✕");
        close.setTextColor(Color.rgb(255, 213, 74));
        close.setTextSize(20);
        close.setPadding((int) (12 * d), 0, (int) (8 * d), 0);
        close.setOnClickListener(v -> stopSelf());
        overlay.addView(close);

        WindowManager window = getSystemService(WindowManager.class);
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                -1, -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.BOTTOM;
        p.y = (int) (90 * d);
        // Geser ke atas atau bawah dengan jari.
        overlay.setOnTouchListener(new View.OnTouchListener() {
            float downY;
            int startY;
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN) {
                    downY = e.getRawY();
                    startY = p.y;
                } else if (e.getAction() == MotionEvent.ACTION_MOVE) {
                    p.y = startY + (int) (downY - e.getRawY());
                    window.updateViewLayout(overlay, p);
                }
                return true;
            }
        });
        window.addView(overlay, p);
    }

    private Notification notification() {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel("subtitle", "Subtitle", NotificationManager.IMPORTANCE_LOW));
        PendingIntent stop = PendingIntent.getService(this, 0,
                new Intent(this, CaptureService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, "subtitle")
                .setSmallIcon(R.drawable.icon)
                .setContentTitle("Subtitle Layar berjalan")
                .setContentText("Ketuk untuk berhenti")
                .setContentIntent(stop)
                .build();
    }

    @Override public void onDestroy() {
        running = false;
        if (worker != null) {
            try { worker.join(1500); } catch (InterruptedException ignored) { }
        }
        if (projection != null) projection.stop();
        if (translator != null) translator.close();
        if (overlay != null) getSystemService(WindowManager.class).removeView(overlay);
        overlay = null;
        caption = null;
        super.onDestroy();
    }
}
