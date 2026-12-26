package jp.twitterfixer.legacyviewer;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.AsyncTask;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class ImageLoader {
    private static final int MAX_IMAGE_BYTES = 4 * 1024 * 1024;
    private static final int MAX_CACHE_ITEMS = 18;
    private final Map<String, Bitmap> cache =
            new LinkedHashMap<String, Bitmap>(20, 0.75f, true) {
                protected boolean removeEldestEntry(
                        Map.Entry<String, Bitmap> eldest) {
                    return size() > MAX_CACHE_ITEMS;
                }
            };
    private final Map<String, List<Target>> pending =
            new HashMap<String, List<Target>>();

    void load(final String url, final ImageView image, final TextView error,
            final int maxWidth, final int maxHeight) {
        final String cacheKey = url + "#" + maxWidth + "x" + maxHeight;
        image.setTag(cacheKey);
        image.setImageBitmap(null);
        error.setVisibility(View.GONE);
        Bitmap cached = cache.get(cacheKey);
        if (cached != null) {
            image.setImageBitmap(cached);
            return;
        }

        Target target = new Target(image, error);
        List<Target> targets = pending.get(cacheKey);
        if (targets != null) {
            targets.add(target);
            return;
        }
        targets = new ArrayList<Target>();
        targets.add(target);
        pending.put(cacheKey, targets);

        new AsyncTask<Void, Void, Bitmap>() {
            protected Bitmap doInBackground(Void... unused) {
                try {
                    return download(url, maxWidth, maxHeight);
                } catch (Exception exception) {
                    return null;
                }
            }

            protected void onPostExecute(Bitmap bitmap) {
                List<Target> waiting = pending.remove(cacheKey);
                if (bitmap != null) {
                    cache.put(cacheKey, bitmap);
                }
                if (waiting == null) return;
                for (int i = 0; i < waiting.size(); i++) {
                    Target view = waiting.get(i);
                    if (!cacheKey.equals(view.image.getTag())) continue;
                    if (bitmap == null) {
                        view.error.setVisibility(View.VISIBLE);
                    } else {
                        view.image.setImageBitmap(bitmap);
                    }
                }
            }
        }.execute();
    }

    private Bitmap download(String address, int maxWidth, int maxHeight)
            throws Exception {
        URL url = new URL(address);
        if (!"https".equalsIgnoreCase(url.getProtocol())) {
            throw new IOException("Image URL must use HTTPS.");
        }
        HttpURLConnection connection = null;
        try {
            connection = open(url);
            int length = connection.getContentLength();
            if (length > MAX_IMAGE_BYTES) {
                throw new IOException("Image response is too large.");
            }
            byte[] data = readImage(connection.getInputStream());
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
            if (bounds.outWidth < 1 || bounds.outHeight < 1) {
                throw new IOException("Image dimensions are invalid.");
            }
            int sample = 1;
            while (bounds.outWidth / sample > maxWidth * 2
                    || bounds.outHeight / sample > maxHeight * 2) {
                sample *= 2;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = sample;
            Bitmap bitmap = BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (bitmap == null) {
                throw new IOException("Image data could not be decoded.");
            }
            return bitmap;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    private byte[] readImage(InputStream stream) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int total = 0;
        int count;
        try {
            while ((count = stream.read(buffer)) != -1) {
                total += count;
                if (total > MAX_IMAGE_BYTES) {
                    throw new IOException("Image response is too large.");
                }
                output.write(buffer, 0, count);
            }
        } finally {
            stream.close();
        }
        return output.toByteArray();
    }

    private HttpURLConnection open(URL url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) url.openConnection();
        connection.setConnectTimeout(12000);
        connection.setReadTimeout(18000);
        connection.setRequestProperty("Accept", "image/*");
        connection.setRequestProperty("User-Agent", "RetroFeed/0.1 (Android)");
        int status = connection.getResponseCode();
        if (status < 200 || status >= 300) {
            connection.disconnect();
            throw new IOException("Image server returned HTTP " + status + ".");
        }
        return connection;
    }

    private static final class Target {
        final ImageView image;
        final TextView error;

        Target(ImageView image, TextView error) {
            this.image = image;
            this.error = error;
        }
    }
}
