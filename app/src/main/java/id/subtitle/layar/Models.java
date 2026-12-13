package id.subtitle.layar;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.function.IntConsumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Mengunduh model pengenal suara sekali saja, lalu dipakai tanpa internet. */
final class Models {
    static File dir(Context c, Language l) {
        return new File(c.getFilesDir(), l.model);
    }

    static void download(Context c, Language l, IntConsumer progress) throws IOException {
        if (dir(c, l).isDirectory()) return;
        File tmp = new File(c.getFilesDir(), "tmp-" + l.model);
        delete(tmp);
        HttpURLConnection con = (HttpURLConnection)
                new URL("https://alphacephei.com/vosk/models/" + l.model + ".zip").openConnection();
        con.setConnectTimeout(20000);
        con.setReadTimeout(30000);
        if (con.getResponseCode() != 200) throw new IOException("Server menjawab " + con.getResponseCode());
        long total = con.getContentLengthLong();
        long[] read = {0};
        InputStream counted = new java.io.FilterInputStream(con.getInputStream()) {
            @Override public int read(byte[] b, int off, int len) throws IOException {
                int n = super.read(b, off, len);
                if (n > 0 && total > 0) progress.accept((int) ((read[0] += n) * 100 / total));
                return n;
            }
        };
        String root = tmp.getCanonicalPath() + File.separator;
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(counted))) {
            byte[] buf = new byte[65536];
            for (ZipEntry e; (e = zip.getNextEntry()) != null; ) {
                File out = new File(tmp, e.getName());
                if (!out.getCanonicalPath().startsWith(root)) throw new IOException("Zip tidak valid");
                if (e.isDirectory()) { out.mkdirs(); continue; }
                out.getParentFile().mkdirs();
                try (OutputStream os = new FileOutputStream(out)) {
                    for (int n; (n = zip.read(buf)) > 0; ) os.write(buf, 0, n);
                }
            }
        }
        if (!new File(tmp, l.model).renameTo(dir(c, l))) throw new IOException("Gagal menyimpan model");
        delete(tmp);
    }

    private static void delete(File f) {
        File[] children = f.listFiles();
        if (children != null) for (File child : children) delete(child);
        f.delete();
    }
}
