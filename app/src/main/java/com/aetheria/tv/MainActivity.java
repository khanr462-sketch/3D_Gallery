package com.aetheria.tv;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.graphics.Color;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.provider.Settings;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;


public class MainActivity extends Activity {

    private WebView webView;
    private StorageBridge bridge;

    /** Let the system control screen brightness (no per-window override). */
    void useSystemBrightness() {
        WindowManager.LayoutParams lp = getWindow().getAttributes();
        lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
        getWindow().setAttributes(lp);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) useSystemBrightness();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        useSystemBrightness();

        webView = new WebView(this);
        setContentView(webView);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);

        // Opaque dark background so the window never shows as plain black while the page loads
        webView.setBackgroundColor(Color.parseColor("#061924"));
        WebView.setWebContentsDebuggingEnabled(true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                view.loadData("<body style='background:#061924;color:#00F0FF;font-family:sans-serif;padding:24px'>"
                        + "Aetheria could not load its page.<br><br>" + description + "</body>",
                        "text/html", "utf-8");
            }
        });
        webView.setWebChromeClient(dialogs());

        bridge = new StorageBridge(this);
        webView.addJavascriptInterface(bridge, "AndroidDirectStorage");
        webView.loadUrl("file:///android_asset/index.html");
    }

    // Runs JavaScript on the page from any thread
    void evaluate(final String js) {
        runOnUiThread(() -> webView.evaluateJavascript(js, null));
    }

    // Hardware / gesture back: the page closes its own layers first; the app exits only when nothing is open
    @Override
    public void onBackPressed() {
        webView.evaluateJavascript(
                "(window.aetheriaBack && window.aetheriaBack()) ? 'handled' : 'exit'",
                value -> {
                    if (value == null || !value.contains("handled")) finish();
                });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == StorageBridge.REQ_PERMS) {
            evaluate("window.onDirectStoragePermissionResult && window.onDirectStoragePermissionResult()");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        // User approved (or declined) the system delete prompt: refresh the lists either way
        if (requestCode == StorageBridge.REQ_DELETE) {
            bridge.refreshAfterDelete();
        }
    }

    // The page uses confirm() and prompt(); WebView needs these handlers to show dialogs
    private WebChromeClient dialogs() {
        return new WebChromeClient() {
            @Override
            public boolean onJsAlert(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton("OK", (d, w) -> result.confirm())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsConfirm(WebView view, String url, String message, JsResult result) {
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setPositiveButton("OK", (d, w) -> result.confirm())
                        .setNegativeButton("Cancel", (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }

            @Override
            public boolean onJsPrompt(WebView view, String url, String message, String defaultValue, JsPromptResult result) {
                final EditText input = new EditText(MainActivity.this);
                input.setText(defaultValue);
                new AlertDialog.Builder(MainActivity.this)
                        .setMessage(message)
                        .setView(input)
                        .setPositiveButton("OK", (d, w) -> result.confirm(input.getText().toString()))
                        .setNegativeButton("Cancel", (d, w) -> result.cancel())
                        .setOnCancelListener(d -> result.cancel())
                        .show();
                return true;
            }
        };
    }

    // ---------- Native storage bridge (exposed to the page as window.AndroidDirectStorage) ----------
/**
 * Exposed to the page as window.AndroidDirectStorage.
 * Methods annotated @JavascriptInterface run on a background thread, so work is
 * done on threads and results are pushed back with window.onDirectXxx() callbacks.
 */
public static class StorageBridge {

    static final int REQ_PERMS = 101;
    static final int REQ_DELETE = 102;

    private final MainActivity activity;
    private volatile String foldersJson = "{\"folders\":[],\"recent\":[]}";
    private volatile String folderItemsJson = "[]";
    private volatile String lastFolderId = null;

    StorageBridge(MainActivity activity) {
        this.activity = activity;
    }

    static class Item {
        String id, name, path, uri, mime, bucketId, bucketName;
        boolean isVideo, isAudio;
        long size, dateAdded;
    }

    static String[] requiredPermissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            return new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO};
        }
        return new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
    }

    // ---------- permissions ----------

    private static final Map<String, String> smallThumbCache = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > 300;
                }
            });

    /**
     * A small (about 320 px) JPEG data: URL of a photo, for the folder grid. Decoding the full-size photo
     * for every tile is what made the grid slow. Returns "" if it cannot be made; the page then uses the full file.
     */
    @JavascriptInterface
    public String getSmallThumbDataUrl(String uriString) {
        if (uriString == null || uriString.isEmpty()) return "";
        String cached = smallThumbCache.get(uriString);
        if (cached != null) return cached;
        try {
            android.net.Uri uri = android.net.Uri.parse(uriString);
            android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (java.io.InputStream in = activity.getContentResolver().openInputStream(uri)) {
                android.graphics.BitmapFactory.decodeStream(in, null, o);
            }
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 320 && o.outHeight / (sample * 2) >= 320) sample *= 2;
            o.inJustDecodeBounds = false;
            o.inSampleSize = sample;
            android.graphics.Bitmap bmp;
            try (java.io.InputStream in = activity.getContentResolver().openInputStream(uri)) {
                bmp = android.graphics.BitmapFactory.decodeStream(in, null, o);
            }
            if (bmp == null) return "";
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, bos);
            bmp.recycle();
            String url = "data:image/jpeg;base64," + android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP);
            smallThumbCache.put(uriString, url);
            return url;
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * Small JPEG (as a data: URL) of a photo, or of a frame from a video, for on-device face scanning.
     * A data: URL can be drawn to a canvas without tainting it, so the page can read its pixels.
     */
    @JavascriptInterface
    public String getFaceThumbDataUrl(String uriString, boolean isVideo) {
        try {
            android.net.Uri uri = android.net.Uri.parse(uriString);
            android.graphics.Bitmap bmp;
            if (isVideo) {
                bmp = null;
                android.media.MediaMetadataRetriever r = new android.media.MediaMetadataRetriever();
                try {
                    r.setDataSource(activity, uri);
                    long[] times = {1000000L, 0L, 5000000L};
                    for (long t : times) {
                        bmp = r.getFrameAtTime(t, android.media.MediaMetadataRetriever.OPTION_CLOSEST_SYNC);
                        if (bmp != null) break;
                    }
                    if (bmp == null) bmp = r.getFrameAtTime();
                } catch (Exception ignored) {
                    bmp = null;
                } finally {
                    try { r.release(); } catch (Exception ignored) { }
                }
            } else {
                android.graphics.BitmapFactory.Options probe = new android.graphics.BitmapFactory.Options();
                probe.inJustDecodeBounds = true;
                try (java.io.InputStream in = activity.getContentResolver().openInputStream(uri)) {
                    android.graphics.BitmapFactory.decodeStream(in, null, probe);
                }
                int sample = 1;
                while (Math.max(probe.outWidth, probe.outHeight) / sample > 640) sample *= 2;
                android.graphics.BitmapFactory.Options opts = new android.graphics.BitmapFactory.Options();
                opts.inSampleSize = sample;
                try (java.io.InputStream in = activity.getContentResolver().openInputStream(uri)) {
                    bmp = android.graphics.BitmapFactory.decodeStream(in, null, opts);
                }
            }
            if (bmp == null) return "";
            if (!isVideo) {
                // phone photos store rotation as metadata; apply it so faces are upright
                int rot = 0;
                try (java.io.InputStream ein = activity.getContentResolver().openInputStream(uri)) {
                    android.media.ExifInterface ex = new android.media.ExifInterface(ein);
                    int o = ex.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION,
                            android.media.ExifInterface.ORIENTATION_NORMAL);
                    if (o == android.media.ExifInterface.ORIENTATION_ROTATE_90) rot = 90;
                    else if (o == android.media.ExifInterface.ORIENTATION_ROTATE_180) rot = 180;
                    else if (o == android.media.ExifInterface.ORIENTATION_ROTATE_270) rot = 270;
                } catch (Exception ignored) {
                }
                if (rot != 0) {
                    android.graphics.Matrix m = new android.graphics.Matrix();
                    m.postRotate(rot);
                    bmp = android.graphics.Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
                }
            }
            int w = bmp.getWidth(), h = bmp.getHeight();
            float scale = Math.min(1f, 640f / Math.max(w, h));
            if (scale < 1f) {
                bmp = android.graphics.Bitmap.createScaledBitmap(bmp, Math.round(w * scale), Math.round(h * scale), true);
            }
            java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
            bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 85, bos);
            return "data:image/jpeg;base64," + android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    @JavascriptInterface
    public boolean hasPermission() {
        if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) return true;
        for (String p : requiredPermissions()) {
            if (activity.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false;
        }
        return true;
    }

    @JavascriptInterface
    public void requestPermission() {
        activity.runOnUiThread(() -> activity.requestPermissions(requiredPermissions(), REQ_PERMS));
    }

    @JavascriptInterface
    public void requestAllFilesAccess() {
        activity.runOnUiThread(() -> {
            try {
                if (Build.VERSION.SDK_INT >= 30) {
                    Intent i = new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                            Uri.parse("package:" + activity.getPackageName()));
                    activity.startActivity(i);
                } else {
                    activity.requestPermissions(requiredPermissions(), REQ_PERMS);
                }
            } catch (Exception e) {
                activity.startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION));
            }
        });
    }

    // ---------- scanning ----------

    @JavascriptInterface
    public void scanStorageAsync() {
        new Thread(() -> {
            try {
                List<Item> all = queryMedia(null);

                LinkedHashMap<String, List<Item>> byBucket = new LinkedHashMap<>();
                for (Item it : all) {
                    byBucket.computeIfAbsent(it.bucketId, k -> new ArrayList<>()).add(it);
                }
                List<Map.Entry<String, List<Item>>> entries = new ArrayList<>(byBucket.entrySet());
                entries.sort((a, b) -> b.getValue().size() - a.getValue().size());

                JSONArray folders = new JSONArray();
                for (Map.Entry<String, List<Item>> en : entries) {
                    List<Item> list = en.getValue();
                    long total = 0;
                    for (Item it : list) total += it.size;
                    JSONObject f = new JSONObject();
                    f.put("id", en.getKey());
                    f.put("name", list.get(0).bucketName);
                    f.put("count", list.size());
                    f.put("sizeFormatted", formatSize(total));
                    folders.put(f);
                }

                JSONArray recent = new JSONArray();
                int limit = Math.min(all.size(), 300);
                for (int i = 0; i < limit; i++) recent.put(toJson(all.get(i)));

                JSONObject out = new JSONObject();
                out.put("folders", folders);
                out.put("recent", recent);
                foldersJson = out.toString();
            } catch (Exception e) {
                e.printStackTrace();
            }
            activity.evaluate("window.onDirectStorageScanned && window.onDirectStorageScanned()");
        }).start();
    }

    @JavascriptInterface
    public String getCachedFoldersJson() {
        return foldersJson;
    }

    @JavascriptInterface
    public void loadFolderItemsAsync(final String folderId) {
        lastFolderId = folderId;
        new Thread(() -> {
            try {
                JSONArray arr = new JSONArray();
                for (Item it : queryMedia(folderId)) arr.put(toJson(it));
                folderItemsJson = arr.toString();
            } catch (Exception e) {
                e.printStackTrace();
            }
            activity.evaluate("window.onDirectFolderLoaded && window.onDirectFolderLoaded()");
        }).start();
    }

    @JavascriptInterface
    public String getCachedFolderItemsJson() {
        return folderItemsJson;
    }

    // Called after the system delete prompt returns
    public void refreshAfterDelete() {
        scanStorageAsync();
        if (lastFolderId != null) loadFolderItemsAsync(lastFolderId);
    }

    // ---------- delete / share / brightness ----------

    @JavascriptInterface
    public boolean deleteMedia(String uri, String path) {
        try {
            return activity.getContentResolver().delete(Uri.parse(uri), null, null) > 0;
        } catch (SecurityException se) {
            // Android 11+: files this app did not create need the user's approval
            List<Uri> list = new ArrayList<>();
            list.add(Uri.parse(uri));
            requestBatchDelete(list);
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Takes a JSON array of {"uri": "..."} and returns a JSON array of booleans.
     * On Android 11+ all files go into ONE system delete prompt, so the user
     * confirms once for the whole selection; results arrive afterwards via refreshAfterDelete().
     */
    @JavascriptInterface
    public String deleteMediaBatch(String json) {
        List<Uri> uris = new ArrayList<>();
        int n;
        try {
            JSONArray arr = new JSONArray(json);
            n = arr.length();
            for (int i = 0; i < n; i++) {
                uris.add(Uri.parse(arr.getJSONObject(i).getString("uri")));
            }
        } catch (JSONException e) {
            return "[]";
        }

        JSONArray results = new JSONArray();
        if (Build.VERSION.SDK_INT >= 30) {
            requestBatchDelete(uris);
            for (int i = 0; i < n; i++) results.put(false);
        } else {
            ContentResolver cr = activity.getContentResolver();
            for (Uri u : uris) {
                boolean ok;
                try {
                    ok = cr.delete(u, null, null) > 0;
                } catch (Exception e) {
                    ok = false;
                }
                results.put(ok);
            }
        }
        return results.toString();
    }

    private void requestBatchDelete(final List<Uri> uris) {
        if (Build.VERSION.SDK_INT < 30 || uris.isEmpty()) return;
        activity.runOnUiThread(() -> {
            try {
                PendingIntent pi = MediaStore.createDeleteRequest(activity.getContentResolver(), uris);
                activity.startIntentSenderForResult(pi.getIntentSender(), REQ_DELETE, null, 0, 0, 0);
            } catch (Exception e) {
                e.printStackTrace();
            }
        });
    }

    /** Plays a video in the built-in Media3 player (handles MKV and more). */
    @JavascriptInterface
    public void playBuiltIn(final String uri) {
        activity.runOnUiThread(() -> {
            Intent i = new Intent(activity, PlayerActivity.class);
            i.putExtra(PlayerActivity.EXTRA_URI, uri);
            String mime = null;
            try { mime = activity.getContentResolver().getType(Uri.parse(uri)); } catch (Exception ignored) { }
            boolean audio = (mime != null && mime.startsWith("audio/")) || uri.contains("/audio/");
            i.putExtra(PlayerActivity.EXTRA_AUDIO, audio);
            activity.startActivity(i);
        });
    }

    /** Plays a folder's files in the built-in player: auto next and loop work across them. */
    @JavascriptInterface
    public void playList(final String urisJson, final int index, final boolean audio) {
        activity.runOnUiThread(() -> {
            try {
                org.json.JSONArray arr = new org.json.JSONArray(urisJson);
                String[] uris = new String[arr.length()];
                for (int k = 0; k < uris.length; k++) uris[k] = arr.getString(k);
                if (uris.length == 0) return;
                Intent i = new Intent(activity, PlayerActivity.class);
                i.putExtra(PlayerActivity.EXTRA_URIS, uris);
                i.putExtra(PlayerActivity.EXTRA_INDEX, Math.max(0, Math.min(index, uris.length - 1)));
                i.putExtra(PlayerActivity.EXTRA_AUDIO, audio);
                activity.startActivity(i);
            } catch (Exception ignored) {
            }
        });
    }

    /** Fallback for very large videos: hand the file to the phone's own video app. */
    @JavascriptInterface
    public void openVideoExternal(final String uri, String path, final String mime) {
        activity.runOnUiThread(() -> {
            try {
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(android.net.Uri.parse(uri), mime == null || mime.isEmpty() ? "video/*" : mime);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivity(Intent.createChooser(i, "Play video with"));
            } catch (Exception e) {
                /* no app available */
            }
        });
    }

    @JavascriptInterface
    public void shareMedia(final String uri, String path, final String mime) {
        activity.runOnUiThread(() -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(mime == null || mime.isEmpty() ? "*/*" : mime);
            send.putExtra(Intent.EXTRA_STREAM, Uri.parse(uri));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(send, "Share media"));
        });
    }

    /** Full-screen video: hides the status and navigation bars (on) or restores them (off). */
    @JavascriptInterface
    public void setImmersive(final boolean on) {
        activity.runOnUiThread(() -> {
            android.view.View d = activity.getWindow().getDecorView();
            if (on) {
                d.setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | android.view.View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | android.view.View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | android.view.View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | android.view.View.SYSTEM_UI_FLAG_FULLSCREEN
                        | android.view.View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            } else {
                d.setSystemUiVisibility(android.view.View.SYSTEM_UI_FLAG_VISIBLE);
            }
        });
    }

    /** Opens the system Cast / screen-mirroring page so the phone screen can be shared to a TV. */
    @JavascriptInterface
    public void openCastSettings() {
        activity.runOnUiThread(() -> {
            String[] actions = {"android.settings.CAST_SETTINGS", "android.settings.WIFI_DISPLAY_SETTINGS"};
            for (String a : actions) {
                try {
                    Intent i = new Intent(a);
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    activity.startActivity(i);
                    return;
                } catch (Exception e) { /* try the next one */ }
            }
            try {
                activity.startActivity(new Intent(Settings.ACTION_SETTINGS));
            } catch (Exception e) { /* nothing to open */ }
        });
    }

    /** Video rotation: "landscape" = fixed horizontal, "auto" = follow device rotation, else default. */
    @JavascriptInterface
    public void setOrientation(final String mode) {
        activity.runOnUiThread(() -> {
            int o;
            if ("landscape".equals(mode)) o = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE;
            else if ("auto".equals(mode)) o = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR;
            else o = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED;
            activity.setRequestedOrientation(o);
        });
    }

    @JavascriptInterface
    public void setBrightness(final double level) {
        activity.runOnUiThread(() -> {
            WindowManager.LayoutParams lp = activity.getWindow().getAttributes();
            lp.screenBrightness = (float) Math.max(0.01, Math.min(1.0, level));
            activity.getWindow().setAttributes(lp);
        });
    }

    /** Hand brightness back to the system (no per-window override). */
    @JavascriptInterface
    public void resetBrightness() {
        activity.runOnUiThread(() -> {
            WindowManager.LayoutParams lp = activity.getWindow().getAttributes();
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
            activity.getWindow().setAttributes(lp);
        });
    }

    /** Current system screen brightness, 0..1. */
    @JavascriptInterface
    public float getSystemBrightness() {
        try {
            int v = android.provider.Settings.System.getInt(activity.getContentResolver(),
                    android.provider.Settings.System.SCREEN_BRIGHTNESS);
            return Math.max(0.05f, Math.min(1f, v / 255f));
        } catch (Exception e) {
            return 0.6f;
        }
    }

    // ---------- MediaStore queries ----------

    private List<Item> queryMedia(String bucketId) {
        List<Item> out = new ArrayList<>();
        out.addAll(query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, false, bucketId));
        out.addAll(query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, bucketId));
        out.addAll(queryAudio(bucketId));
        Collections.sort(out, (a, b) -> Long.compare(b.dateAdded, a.dateAdded));
        return out;
    }

    /** Audio files (MP3, M4A, etc.). Folders for audio are the folder the file sits in. */
    private List<Item> queryAudio(String bucketId) {
        List<Item> out = new ArrayList<>();
        String[] proj = {
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.DATE_ADDED
        };
        ContentResolver cr = activity.getContentResolver();
        try (Cursor c = cr.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, proj, null, null,
                MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
            if (c == null) return out;
            while (c.moveToNext()) {
                long id = c.getLong(0);
                String path = c.getString(2);
                String dir = parentDir(path);
                String key = "aud:" + dir;
                if (bucketId != null && !bucketId.equals(key)) continue;
                Item it = new Item();
                it.id = String.valueOf(id);
                it.name = c.getString(1);
                it.path = path;
                it.mime = c.getString(3);
                it.size = c.getLong(4);
                it.bucketId = key;
                it.bucketName = dirName(dir);
                it.dateAdded = c.getLong(5);
                it.isAudio = true;
                it.uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString();
                out.add(it);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return out;
    }

    static String parentDir(String path) {
        if (path == null) return "";
        int i = path.lastIndexOf('/');
        return i > 0 ? path.substring(0, i) : "";
    }

    static String dirName(String dir) {
        int i = dir.lastIndexOf('/');
        String n = i >= 0 ? dir.substring(i + 1) : dir;
        return n.isEmpty() ? "Storage" : n;
    }

    private List<Item> query(Uri collection, boolean isVideo, String bucketId) {
        List<Item> out = new ArrayList<>();
        String[] proj = {
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATA,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.BUCKET_ID,
                MediaStore.MediaColumns.BUCKET_DISPLAY_NAME,
                MediaStore.MediaColumns.DATE_ADDED
        };
        String sel = null;
        String[] args = null;
        if (bucketId != null) {
            sel = MediaStore.MediaColumns.BUCKET_ID + "=?";
            args = new String[]{bucketId};
        }
        ContentResolver cr = activity.getContentResolver();
        try (Cursor c = cr.query(collection, proj, sel, args,
                MediaStore.MediaColumns.DATE_ADDED + " DESC")) {
            if (c == null) return out;
            while (c.moveToNext()) {
                long id = c.getLong(0);
                Item it = new Item();
                it.id = String.valueOf(id);
                it.name = c.getString(1);
                it.path = c.getString(2);
                it.mime = c.getString(3);
                it.size = c.getLong(4);
                String bid = c.getString(5);
                it.bucketId = bid == null ? "0" : bid;
                String bname = c.getString(6);
                it.bucketName = bname == null ? "Storage" : bname;
                it.dateAdded = c.getLong(7);
                it.isVideo = isVideo;
                it.uri = ContentUris.withAppendedId(collection, id).toString();
                out.add(it);
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return out;
    }

    private static JSONObject toJson(Item it) throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", it.id);
        o.put("name", it.name == null ? "Media" : it.name);
        o.put("path", it.path == null ? "" : it.path);
        o.put("contentUri", it.uri);
        o.put("url", it.uri);
        o.put("thumb", it.uri);
        o.put("isVideo", it.isVideo);
        o.put("isAudio", it.isAudio);
        o.put("mime", it.mime == null ? (it.isAudio ? "audio/mpeg" : it.isVideo ? "video/mp4" : "image/jpeg") : it.mime);
        o.put("sizeFormatted", formatSize(it.size));
        o.put("sizeBytes", it.size);
        o.put("dateMs", it.dateAdded * 1000L);
        o.put("folderId", it.bucketId);
        o.put("folderName", it.bucketName);
        return o;
    }

    static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        double kb = bytes / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }
}
}
