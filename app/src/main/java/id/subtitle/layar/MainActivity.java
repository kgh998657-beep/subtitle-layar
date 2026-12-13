package id.subtitle.layar;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import com.google.mlkit.nl.translate.TranslateLanguage;
import com.google.mlkit.nl.translate.Translation;
import com.google.mlkit.nl.translate.Translator;
import com.google.mlkit.nl.translate.TranslatorOptions;

public class MainActivity extends Activity {
    private static final int REQ_PERMISSION = 1, REQ_CAPTURE = 2;
    private Spinner spinner;
    private Button start;
    private TextView status;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (24 * getResources().getDisplayMetrics().density);
        box.setPadding(pad, pad, pad, pad);

        TextView title = text("Subtitle Layar", 26);
        TextView label = text("Bahasa suara di video (subtitle: Indonesia)", 15);
        spinner = new Spinner(this);
        spinner.setAdapter(new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, Language.values()));
        start = new Button(this);
        start.setText("Mulai");
        start.setOnClickListener(v -> begin());
        Button stop = new Button(this);
        stop.setText("Berhenti");
        stop.setOnClickListener(v -> {
            stopService(new Intent(this, CaptureService.class));
            status.setText("Berhenti.");
        });
        status = text("Saat pertama dipakai, aplikasi mengunduh model (sekitar 80 MB per bahasa). Gunakan Wi-Fi.", 15);

        for (android.view.View v : new android.view.View[]{title, label, spinner, start, stop, status}) box.addView(v);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(box);
        scroll.setFitsSystemWindows(true);
        setContentView(scroll);
    }

    private TextView text(String s, int size) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setPadding(0, 16, 0, 16);
        return t;
    }

    private Language language() { return (Language) spinner.getSelectedItem(); }

    /** Meminta izin satu per satu, lalu menyiapkan model. */
    private void begin() {
        if (!Settings.canDrawOverlays(this)) {
            status.setText("Aktifkan izin \"Tampil di atas aplikasi lain\", lalu kembali dan tekan Mulai.");
            startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName())));
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            String[] wanted = Build.VERSION.SDK_INT >= 33
                    ? new String[]{Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS}
                    : new String[]{Manifest.permission.RECORD_AUDIO};
            requestPermissions(wanted, REQ_PERMISSION);
            return;
        }
        prepare(language());
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) begin();
        else status.setText("Izin rekam audio dibutuhkan untuk membaca suara video.");
    }

    private void prepare(Language lang) {
        setBusy(true);
        status.setText("Menyiapkan pengenal suara…");
        new Thread(() -> {
            try {
                int[] last = {-1};
                Models.download(this, lang, p -> {
                    if (p != last[0]) {
                        last[0] = p;
                        runOnUiThread(() -> status.setText("Mengunduh model suara: " + p + "%"));
                    }
                });
                runOnUiThread(() -> prepareTranslator(lang));
            } catch (Exception e) {
                runOnUiThread(() -> fail("Gagal mengunduh model suara: " + e.getMessage()));
            }
        }).start();
    }

    private void prepareTranslator(Language lang) {
        status.setText("Mengunduh penerjemah (sekali saja)…");
        Translator translator = Translation.getClient(new TranslatorOptions.Builder()
                .setSourceLanguage(lang.code)
                .setTargetLanguage(TranslateLanguage.INDONESIAN)
                .build());
        translator.downloadModelIfNeeded()
                .addOnSuccessListener(x -> {
                    translator.close();
                    status.setText("Pilih \"Seluruh layar\" bila ditanya, lalu izinkan.");
                    MediaProjectionManager m = getSystemService(MediaProjectionManager.class);
                    startActivityForResult(m.createScreenCaptureIntent(), REQ_CAPTURE);
                })
                .addOnFailureListener(e -> {
                    translator.close();
                    fail("Gagal mengunduh penerjemah: " + e.getMessage());
                });
    }

    @Override protected void onActivityResult(int code, int result, Intent data) {
        if (code != REQ_CAPTURE) return;
        setBusy(false);
        if (result != RESULT_OK || data == null) {
            status.setText("Izin ditolak. Tekan Mulai untuk mencoba lagi.");
            return;
        }
        startForegroundService(new Intent(this, CaptureService.class)
                .putExtra("result", result)
                .putExtra("data", data)
                .putExtra("language", language().name()));
        status.setText("Berjalan. Buka aplikasi video dan putar videonya.");
    }

    private void setBusy(boolean busy) {
        start.setEnabled(!busy);
        spinner.setEnabled(!busy);
        if (busy) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void fail(String message) {
        setBusy(false);
        status.setText(message);
    }
}
