package it.tvhere.app.ui;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.util.LruCache;
import android.view.View;
import android.widget.ImageView;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

import it.tvhere.app.R;
import it.tvhere.app.epg.EpgDatabase;
import it.tvhere.app.epg.Program;
import it.tvhere.app.epg.Titles;
import it.tvhere.app.net.Background;
import it.tvhere.app.sources.NovePictures;

/** Program pictures, downloaded once and kept in memory while the app runs. */
public final class Images {
    private static final int MAX_BYTES = 4 * 1024 * 1024;
    private static final LruCache<String, Bitmap> CACHE = new LruCache<>(12 * 1024 * 1024) {
        @Override protected int sizeOf(String key, Bitmap value) {
            return value.getByteCount();
        }
    };

    private Images() {}

    public static void clear() {
        CACHE.evictAll();
    }

    /** Blocking. Prefer guide artwork before consulting the broadcaster. */
    public static java.util.List<String> candidates(EpgDatabase db, Program program) {
        java.util.List<String> urls = db.images(program);
        if (urls.isEmpty() && ("Nove.it".equals(program.channelId()) || "NOVE.HD..149.it".equals(program.channelId()))) {
            String image = NovePictures.find(program.title());
            if (image != null) urls.add(image);
        }
        return urls;
    }

    /** Keep the thumbnail slot stable, even if none of the guide sources has artwork. */
    public static void thumbnail(ImageView view, Program program, int width) {
        Object request = new Object();
        view.setTag(request);
        String url = program.image();
        Bitmap cached = url == null ? null : CACHE.get(url);
        if (cached != null && !Titles.isPlaceholderImage(url)) {
            view.setImageBitmap(cached);
            return;
        }
        view.setImageResource(R.drawable.tv_thumbnail);
        EpgDatabase db = EpgDatabase.get(view.getContext());
        Background.IO.execute(() -> {
            Bitmap picture = tryPicture(url, width);
            if (picture == null) {
                for (String alternative : candidates(db, program)) {
                    if (alternative.equals(url)) continue;
                    picture = tryPicture(alternative, width);
                    if (picture != null) break;
                }
            }
            Bitmap result = picture;
            if (result != null) view.post(() -> {
                if (view.getTag() == request) view.setImageBitmap(result);
            });
        });
    }

    private static Bitmap tryPicture(String url, int width) {
        if (url == null || !url.startsWith("https://") || Titles.isPlaceholderImage(url)) return null;
        Bitmap cached = CACHE.get(url);
        if (cached != null) return cached;
        try {
            Bitmap decoded = decode(download(url), width);
            if (decoded != null) CACHE.put(url, decoded);
            return decoded;
        } catch (IOException | RuntimeException | OutOfMemoryError error) {
            android.util.Log.w("TvHere", "Picture failed: " + error);
            return null;
        }
    }

    /** Shows the first of {@code urls} that loads; hides the view when none does. */
    public static void showFirst(ImageView view, java.util.List<String> urls, int width) {
        if (urls.isEmpty()) {
            view.setVisibility(View.GONE);
            return;
        }
        String url = urls.get(0);
        java.util.List<String> rest = urls.subList(1, urls.size());
        view.setTag(url);
        Bitmap cached = CACHE.get(url);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        Background.IO.execute(() -> {
            Bitmap bitmap = null;
            try {
                if (url.startsWith("https://")) {
                    bitmap = decode(download(url), width);
                    if (bitmap != null) CACHE.put(url, bitmap);
                }
            } catch (IOException | RuntimeException | OutOfMemoryError error) {
                android.util.Log.w("TvHere", "Picture failed: " + error);
            }
            Bitmap result = bitmap;
            view.post(() -> {
                if (!url.equals(view.getTag())) return;
                if (result != null) view.setImageBitmap(result);
                else showFirst(view, rest, width);
            });
        });
    }

    public static void show(ImageView view, String url, int width) {
        if (url == null || !url.startsWith("https://")) {
            view.setVisibility(View.GONE);
            return;
        }
        view.setTag(url);
        Bitmap cached = CACHE.get(url);
        if (cached != null) {
            view.setImageBitmap(cached);
            return;
        }
        Background.IO.execute(() -> {
            Bitmap bitmap = null;
            try {
                bitmap = decode(download(url), width);
                if (bitmap != null) CACHE.put(url, bitmap);
            } catch (IOException | RuntimeException | OutOfMemoryError error) {
                android.util.Log.w("TvHere", "Picture failed: " + error);
            }
            Bitmap result = bitmap;
            view.post(() -> {
                if (!url.equals(view.getTag())) return;
                if (result == null) view.setVisibility(View.GONE);
                else view.setImageBitmap(result);
            });
        });
    }

    private static byte[] download(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(15_000);
        connection.setRequestProperty("User-Agent", "TvHere (Android)");
        try (InputStream in = connection.getInputStream()) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[16384];
            for (int read; (read = in.read(buffer)) > 0; ) {
                bytes.write(buffer, 0, read);
                if (bytes.size() > MAX_BYTES) throw new IOException("Picture too large");
            }
            return bytes.toByteArray();
        } finally {
            connection.disconnect();
        }
    }

    private static Bitmap decode(byte[] data, int width) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = 1;
        while (bounds.outWidth / (options.inSampleSize * 2) >= width) options.inSampleSize *= 2;
        return BitmapFactory.decodeByteArray(data, 0, data.length, options);
    }
}
