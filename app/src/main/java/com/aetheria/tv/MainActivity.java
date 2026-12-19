package com.aetheria.tv;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.graphics.Color;
import android.content.Context;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.media.MediaScannerConnection;
import android.os.CancellationSignal;
import android.print.PageRange;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintDocumentInfo;
import android.print.PrintManager;
import android.text.Layout;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.text.style.AbsoluteSizeSpan;
import android.text.style.ForegroundColorSpan;
import android.text.style.StrikethroughSpan;
import android.text.style.StyleSpan;
import android.text.style.TypefaceSpan;
import android.text.style.UnderlineSpan;
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;
import com.tom_roush.pdfbox.text.TextPosition;
import android.graphics.Rect;
import java.util.TreeSet;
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
import android.graphics.Bitmap;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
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
                        + "Media Studio Pro could not load its page.<br><br>" + description + "</body>",
                        "text/html", "utf-8");
            }
        });
        webView.setWebChromeClient(dialogs());

        bridge = new StorageBridge(this);
        askAllFilesOnceAtInstall();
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

    /** At installation only: asks for All files access once, so every folder and subfolder can be seen. */
    private void askAllFilesOnceAtInstall() {
        if (Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()) return;
        android.content.SharedPreferences prefs = getSharedPreferences("aeth", MODE_PRIVATE);
        if (prefs.getBoolean("allFilesAsked", false)) return;
        prefs.edit().putBoolean("allFilesAsked", true).apply();
        webView.postDelayed(() -> bridge.requestAllFilesAccess(), 1200);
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
    private volatile String lastBrowsePath = "";

    StorageBridge(MainActivity activity) {
        this.activity = activity;
    }

    static class Item {
        String id, name, path, uri, mime, bucketId, bucketName;
        boolean isVideo, isAudio, isDoc, isOther;
        long size, dateAdded;
    }

    static String[] requiredPermissions() {
        if (Build.VERSION.SDK_INT >= 33) {
            return new String[]{Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO};
        }
        return new String[]{Manifest.permission.READ_EXTERNAL_STORAGE};
    }

    // ---------- permissions ----------

    // ---------- Documents: reading and editing ----------
    // Text and CSV are plain files. Word (.docx) and Excel (.xlsx) are zip packages of XML: only the text is
    // changed, the rest of the file (styles, formulas, images) is kept. PDF pages are rendered for reading only.

    private final Set<String> docBackedUp = Collections.synchronizedSet(new HashSet<String>());

    private static String docOk(JSONObject o) {
        try {
            o.put("ok", true);
            return o.toString();
        } catch (JSONException e) {
            return "{\"ok\":true}";
        }
    }

    private static String docErr(Exception e) {
        String msg = e.getMessage() == null ? e.toString() : e.getMessage();
        try {
            return new JSONObject().put("ok", false).put("error", msg).toString();
        } catch (JSONException x) {
            return "{\"ok\":false}";
        }
    }

    private static byte[] readStream(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
        return bos.toByteArray();
    }

    private byte[] readDocBytes(String path, String uri) throws IOException {
        if (path != null && !path.isEmpty()) {
            File f = new File(path);
            if (f.canRead()) {
                try (FileInputStream in = new FileInputStream(f)) {
                    return readStream(in);
                }
            }
        }
        try (InputStream in = activity.getContentResolver().openInputStream(Uri.parse(uri))) {
            if (in == null) throw new IOException("This file cannot be opened");
            return readStream(in);
        }
    }

    /** Writes the file. The first save of each file in a session first keeps a copy in the app's own storage. */
    private void writeDocBytes(String path, byte[] data) throws IOException {
        if (path == null || path.isEmpty()) throw new IOException("This file cannot be changed on this device");
        File f = new File(path);
        if (!f.canWrite()) throw new IOException("This file cannot be changed on this device");
        if (docBackedUp.add(path)) {
            File dir = new File(activity.getFilesDir(), "doc-backups");
            dir.mkdirs();
            try (FileInputStream in = new FileInputStream(f);
                 FileOutputStream out = new FileOutputStream(new File(dir, System.currentTimeMillis() + "-" + f.getName()))) {
                out.write(readStream(in));
            }
        }
        File tmp = new File(f.getParentFile(), f.getName() + ".aeth-tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(data);
            out.getFD().sync();
        }
        if (!tmp.renameTo(f)) {
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(data);
            }
            tmp.delete();
        }
    }

    private static LinkedHashMap<String, byte[]> readZip(byte[] data) throws IOException {
        LinkedHashMap<String, byte[]> parts = new LinkedHashMap<>();
        try (ZipInputStream z = new ZipInputStream(new ByteArrayInputStream(data))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                if (!e.isDirectory()) parts.put(e.getName(), readStream(z));
            }
        }
        return parts;
    }

    private static byte[] writeZip(Map<String, byte[]> parts) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        try (ZipOutputStream z = new ZipOutputStream(bos)) {
            for (Map.Entry<String, byte[]> e : parts.entrySet()) {
                z.putNextEntry(new ZipEntry(e.getKey()));
                z.write(e.getValue());
                z.closeEntry();
            }
        }
        return bos.toByteArray();
    }

    private static Document parseXml(byte[] bytes) throws Exception {
        DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
        try {
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Exception ignored) {
        }
        return f.newDocumentBuilder().parse(new ByteArrayInputStream(bytes));
    }

    private static byte[] toXmlBytes(Document d) throws Exception {
        Transformer t = TransformerFactory.newInstance().newTransformer();
        t.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        t.transform(new DOMSource(d), new StreamResult(bos));
        return bos.toByteArray();
    }

    private static List<Element> elementsOf(NodeList nl) {
        List<Element> out = new ArrayList<>();
        for (int i = 0; i < nl.getLength(); i++) out.add((Element) nl.item(i));
        return out;
    }

    private static String textOfTags(Element el, String tag) {
        StringBuilder sb = new StringBuilder();
        NodeList ts = el.getElementsByTagName(tag);
        for (int i = 0; i < ts.getLength(); i++) sb.append(ts.item(i).getTextContent());
        return sb.toString();
    }

    private static String childText(Element el, String tag) {
        for (Node n = el.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element && tag.equals(((Element) n).getTagName())) return n.getTextContent();
        }
        return "";
    }

    // Plain text (TXT, CSV): the file as UTF-8 text

    @JavascriptInterface
    public String docReadText(String path, String uri) {
        try {
            String s = new String(readDocBytes(path, uri), StandardCharsets.UTF_8);
            if (s.startsWith("\uFEFF")) s = s.substring(1);
            return docOk(new JSONObject().put("text", s));
        } catch (Exception e) {
            return docErr(e);
        }
    }

    @JavascriptInterface
    public String docSaveText(String path, String uri, String text) {
        try {
            writeDocBytes(path, text.getBytes(StandardCharsets.UTF_8));
            return docOk(new JSONObject());
        } catch (Exception e) {
            return docErr(e);
        }
    }

    // Word (.docx): one entry per paragraph, text only

    private static String paragraphText(Element p) {
        return textOfTags(p, "w:t");
    }

    private static void setParagraphText(Document d, Element p, String line) {
        NodeList ts = p.getElementsByTagName("w:t");
        if (ts.getLength() == 0) {
            Element r = d.createElement("w:r");
            Element t = d.createElement("w:t");
            t.setAttribute("xml:space", "preserve");
            t.setTextContent(line);
            r.appendChild(t);
            p.appendChild(r);
            return;
        }
        for (int i = 0; i < ts.getLength(); i++) ts.item(i).setTextContent("");
        Element first = (Element) ts.item(0);
        first.setTextContent(line);
        first.setAttribute("xml:space", "preserve");
    }

    @JavascriptInterface
    public String docReadDocx(String path, String uri) {
        try {
            byte[] xml = readZip(readDocBytes(path, uri)).get("word/document.xml");
            if (xml == null) throw new IOException("This is not a Word (.docx) file");
            JSONArray paras = new JSONArray();
            for (Element p : elementsOf(parseXml(xml).getElementsByTagName("w:p"))) paras.put(paragraphText(p));
            return docOk(new JSONObject().put("paras", paras));
        } catch (Exception e) {
            return docErr(e);
        }
    }

    @JavascriptInterface
    public String docSaveDocx(String path, String uri, String text) {
        try {
            Map<String, byte[]> parts = readZip(readDocBytes(path, uri));
            byte[] xml = parts.get("word/document.xml");
            if (xml == null) throw new IOException("This is not a Word (.docx) file");
            Document d = parseXml(xml);
            List<Element> ps = elementsOf(d.getElementsByTagName("w:p"));
            if (ps.isEmpty()) throw new IOException("This Word file has no paragraphs to edit");
            String[] lines = text.split("\n", -1);
            int common = Math.min(ps.size(), lines.length);
            for (int i = 0; i < common; i++) setParagraphText(d, ps.get(i), lines[i]);
            for (int i = lines.length; i < ps.size(); i++) {
                Element p = ps.get(i);
                p.getParentNode().removeChild(p);
            }
            Element anchor = ps.get(ps.size() - 1);
            for (int i = ps.size(); i < lines.length; i++) {
                Element np = (Element) anchor.cloneNode(true);
                setParagraphText(d, np, lines[i]);
                anchor.getParentNode().insertBefore(np, anchor.getNextSibling());
                anchor = np;
            }
            parts.put("word/document.xml", toXmlBytes(d));
            writeDocBytes(path, writeZip(parts));
            return docOk(new JSONObject());
        } catch (Exception e) {
            return docErr(e);
        }
    }

    // Excel (.xlsx): sheets as rows of text; formula cells are shown but not changed

    private static int colIndex(String ref) {
        int col = 0;
        int i = 0;
        while (i < ref.length() && Character.isLetter(ref.charAt(i))) {
            col = col * 26 + (Character.toUpperCase(ref.charAt(i)) - 'A' + 1);
            i++;
        }
        return col - 1;
    }

    private static int rowIndex(String ref) {
        int i = 0;
        while (i < ref.length() && Character.isLetter(ref.charAt(i))) i++;
        return Integer.parseInt(ref.substring(i)) - 1;
    }

    private static String colLetters(int c) {
        StringBuilder sb = new StringBuilder();
        c++;
        while (c > 0) {
            int m = (c - 1) % 26;
            sb.insert(0, (char) ('A' + m));
            c = (c - 1) / 26;
        }
        return sb.toString();
    }

    private static List<String> sharedStrings(Map<String, byte[]> parts) throws Exception {
        List<String> shared = new ArrayList<>();
        byte[] ss = parts.get("xl/sharedStrings.xml");
        if (ss != null) {
            for (Element si : elementsOf(parseXml(ss).getElementsByTagName("si"))) shared.add(textOfTags(si, "t"));
        }
        return shared;
    }

    private static String cellText(Element c, List<String> shared) {
        String type = c.getAttribute("t");
        if ("inlineStr".equals(type)) return textOfTags(c, "t");
        String v = childText(c, "v").trim();
        if ("s".equals(type)) {
            try {
                int idx = Integer.parseInt(v);
                return idx >= 0 && idx < shared.size() ? shared.get(idx) : "";
            } catch (NumberFormatException e) {
                return "";
            }
        }
        if ("b".equals(type)) return "1".equals(v) ? "TRUE" : "FALSE";
        return v;
    }

    /** Sheet names and their part paths, in workbook order. */
    private static List<String[]> sheetList(Map<String, byte[]> parts) throws Exception {
        Document wb = parseXml(parts.get("xl/workbook.xml"));
        Map<String, String> rel = new HashMap<>();
        byte[] relXml = parts.get("xl/_rels/workbook.xml.rels");
        if (relXml != null) {
            for (Element r : elementsOf(parseXml(relXml).getElementsByTagName("Relationship"))) {
                rel.put(r.getAttribute("Id"), r.getAttribute("Target"));
            }
        }
        List<String[]> out = new ArrayList<>();
        for (Element s : elementsOf(wb.getElementsByTagName("sheet"))) {
            String target = rel.get(s.getAttribute("r:id"));
            if (target == null) continue;
            String part = target.startsWith("/") ? target.substring(1) : "xl/" + target;
            out.add(new String[]{s.getAttribute("name"), part});
        }
        return out;
    }

    @JavascriptInterface
    public String docReadXlsx(String path, String uri) {
        try {
            Map<String, byte[]> parts = readZip(readDocBytes(path, uri));
            List<String> shared = sharedStrings(parts);
            JSONArray sheets = new JSONArray();
            for (String[] sh : sheetList(parts)) {
                byte[] sx = parts.get(sh[1]);
                JSONArray rows = new JSONArray();
                JSONArray formulas = new JSONArray();
                if (sx != null) {
                    Document sd = parseXml(sx);
                    Map<Integer, Map<Integer, String>> grid = new TreeMap<>();
                    int maxRow = -1;
                    int maxCol = -1;
                    for (Element c : elementsOf(sd.getElementsByTagName("c"))) {
                        String ref = c.getAttribute("r");
                        if (ref.isEmpty()) continue;
                        int r = rowIndex(ref);
                        int col = colIndex(ref);
                        Map<Integer, String> cells = grid.get(r);
                        if (cells == null) {
                            cells = new TreeMap<>();
                            grid.put(r, cells);
                        }
                        cells.put(col, cellText(c, shared));
                        maxRow = Math.max(maxRow, r);
                        maxCol = Math.max(maxCol, col);
                        if (c.getElementsByTagName("f").getLength() > 0) formulas.put(ref);
                    }
                    for (int r = 0; r <= maxRow; r++) {
                        Map<Integer, String> cells = grid.get(r);
                        JSONArray row = new JSONArray();
                        for (int c = 0; c <= maxCol; c++) {
                            row.put(cells != null && cells.containsKey(c) ? cells.get(c) : "");
                        }
                        rows.put(row);
                    }
                }
                sheets.put(new JSONObject().put("name", sh[0]).put("rows", rows).put("formulas", formulas));
            }
            return docOk(new JSONObject().put("sheets", sheets));
        } catch (Exception e) {
            return docErr(e);
        }
    }

    private static final Pattern PLAIN_NUMBER = Pattern.compile("(0|-?[1-9][0-9]*)(\\.[0-9]+)?([eE][-+]?[0-9]+)?");

    private static Element createCell(Document sd, Element sheetData, String ref) {
        int r = rowIndex(ref);
        int col = colIndex(ref);
        Element rowEl = null;
        Node before = null;
        for (Element e : elementsOf(sheetData.getElementsByTagName("row"))) {
            String rr = e.getAttribute("r");
            if (rr.isEmpty()) continue;
            int idx = Integer.parseInt(rr) - 1;
            if (idx == r) {
                rowEl = e;
                break;
            }
            if (idx > r && before == null) before = e;
        }
        if (rowEl == null) {
            rowEl = sd.createElement("row");
            rowEl.setAttribute("r", String.valueOf(r + 1));
            sheetData.insertBefore(rowEl, before);
        }
        Element cell = sd.createElement("c");
        cell.setAttribute("r", ref);
        Node beforeCell = null;
        for (Element c2 : elementsOf(rowEl.getElementsByTagName("c"))) {
            if (colIndex(c2.getAttribute("r")) > col) {
                beforeCell = c2;
                break;
            }
        }
        rowEl.insertBefore(cell, beforeCell);
        return cell;
    }

    private static void setCellValue(Document sd, Element cell, String value) {
        while (cell.getFirstChild() != null) cell.removeChild(cell.getFirstChild());
        if (value.isEmpty()) {
            cell.removeAttribute("t");
            return;
        }
        if (PLAIN_NUMBER.matcher(value).matches()) {
            cell.removeAttribute("t");
            Element v = sd.createElement("v");
            v.setTextContent(value);
            cell.appendChild(v);
        } else {
            cell.setAttribute("t", "inlineStr");
            Element is = sd.createElement("is");
            Element t = sd.createElement("t");
            t.setAttribute("xml:space", "preserve");
            t.setTextContent(value);
            is.appendChild(t);
            cell.appendChild(is);
        }
    }

    @JavascriptInterface
    public String docSaveXlsx(String path, String uri, String sheetsJson) {
        try {
            Map<String, byte[]> parts = readZip(readDocBytes(path, uri));
            List<String> shared = sharedStrings(parts);
            JSONArray in = new JSONArray(sheetsJson);
            List<String[]> sheets = sheetList(parts);
            for (int si = 0; si < in.length() && si < sheets.size(); si++) {
                String part = sheets.get(si)[1];
                byte[] sx = parts.get(part);
                if (sx == null) continue;
                JSONArray rows = in.getJSONObject(si).getJSONArray("rows");
                Document sd = parseXml(sx);
                Element sheetData = (Element) sd.getElementsByTagName("sheetData").item(0);
                if (sheetData == null) continue;
                Map<String, Element> byRef = new HashMap<>();
                for (Element c : elementsOf(sd.getElementsByTagName("c"))) byRef.put(c.getAttribute("r"), c);
                for (int r = 0; r < rows.length(); r++) {
                    JSONArray row = rows.getJSONArray(r);
                    for (int c = 0; c < row.length(); c++) {
                        String ref = colLetters(c) + (r + 1);
                        String value = row.isNull(c) ? "" : row.optString(c, "");
                        Element cell = byRef.get(ref);
                        if (cell != null && cell.getElementsByTagName("f").getLength() > 0) continue;
                        String current = cell == null ? "" : cellText(cell, shared);
                        if (value.equals(current)) continue;
                        if (cell == null) {
                            if (value.isEmpty()) continue;
                            cell = createCell(sd, sheetData, ref);
                            byRef.put(ref, cell);
                        }
                        setCellValue(sd, cell, value);
                    }
                }
                parts.put(part, toXmlBytes(sd));
            }
            // Ask Excel to recalculate formulas when the file opens, so results match the edited values
            Document wbDoc = parseXml(parts.get("xl/workbook.xml"));
            NodeList calc = wbDoc.getElementsByTagName("calcPr");
            if (calc.getLength() > 0) {
                ((Element) calc.item(0)).setAttribute("fullCalcOnLoad", "1");
                parts.put("xl/workbook.xml", toXmlBytes(wbDoc));
            }
            writeDocBytes(path, writeZip(parts));
            return docOk(new JSONObject());
        } catch (Exception e) {
            return docErr(e);
        }
    }

    // PDF: pages rendered as pictures (reading only)

    private ParcelFileDescriptor openPdf(String path, String uri) throws IOException {
        if (path != null && !path.isEmpty() && new File(path).canRead()) {
            return ParcelFileDescriptor.open(new File(path), ParcelFileDescriptor.MODE_READ_ONLY);
        }
        ParcelFileDescriptor pfd = activity.getContentResolver().openFileDescriptor(Uri.parse(uri), "r");
        if (pfd == null) throw new IOException("This file cannot be opened");
        return pfd;
    }

    @JavascriptInterface
    public String pdfPageCount(String path, String uri) {
        try (ParcelFileDescriptor pfd = openPdf(path, uri)) {
            PdfRenderer r = new PdfRenderer(pfd);
            int n = r.getPageCount();
            r.close();
            return docOk(new JSONObject().put("pages", n));
        } catch (Exception e) {
            return docErr(e);
        }
    }

    @JavascriptInterface
    public String pdfPageImage(String path, String uri, int page, int width) {
        try (ParcelFileDescriptor pfd = openPdf(path, uri)) {
            PdfRenderer r = new PdfRenderer(pfd);
            try {
                PdfRenderer.Page p = r.openPage(page);
                float scale = Math.max(0.5f, width / (float) p.getWidth());
                Bitmap bmp = Bitmap.createBitmap(Math.round(p.getWidth() * scale),
                        Math.round(p.getHeight() * scale), Bitmap.Config.ARGB_8888);
                bmp.eraseColor(Color.WHITE);
                p.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                p.close();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                bmp.compress(Bitmap.CompressFormat.JPEG, 85, bos);
                bmp.recycle();
                String url = "data:image/jpeg;base64,"
                        + android.util.Base64.encodeToString(bos.toByteArray(), android.util.Base64.NO_WRAP);
                return docOk(new JSONObject().put("url", url));
            } finally {
                r.close();
            }
        } catch (Exception e) {
            return docErr(e);
        }
    }

    // ---------- Word: rich text (bold, italic, underline, strike, size, colour, font, alignment) ----------
    // Each paragraph keeps its own paragraph settings (style, numbering, spacing). Paragraphs with pictures,
    // links, fields or tables are shown but never changed.

    private static Element firstChildTag(Element el, String tag) {
        if (el == null) return null;
        for (Node n = el.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element && tag.equals(((Element) n).getTagName())) return (Element) n;
        }
        return null;
    }

    private static boolean onOff(Element rPr, String tag) {
        Element el = firstChildTag(rPr, tag);
        if (el == null) return false;
        String v = el.getAttribute("w:val");
        return !("0".equals(v) || "false".equals(v) || "none".equals(v));
    }

    private static String runText(Element r) {
        StringBuilder sb = new StringBuilder();
        for (Node n = r.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element)) continue;
            String tag = ((Element) n).getTagName();
            if ("w:t".equals(tag)) sb.append(n.getTextContent());
            else if ("w:tab".equals(tag)) sb.append('\t');
            else if ("w:br".equals(tag)) sb.append('\n');
        }
        return sb.toString();
    }

    private static final String[] KEEP_TAGS = {"w:drawing", "w:pict", "w:hyperlink", "w:fldSimple", "w:fldChar",
            "w:instrText", "w:object", "w:sdt"};

    private static List<Element> bodyBlocks(Element body) {
        List<Element> out = new ArrayList<>();
        for (Node n = body.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element) {
                String tag = ((Element) n).getTagName();
                if ("w:p".equals(tag) || "w:tbl".equals(tag)) out.add((Element) n);
            }
        }
        return out;
    }

    private static JSONObject richBlock(Element el) throws JSONException {
        JSONObject o = new JSONObject();
        if ("w:tbl".equals(el.getTagName())) {
            String t = textOfTags(el, "w:t");
            o.put("type", "tbl").put("keep", true).put("text", "[Table] " + (t.length() > 60 ? t.substring(0, 60) + "…" : t));
            return o;
        }
        o.put("type", "p");
        boolean keep = false;
        for (String tag : KEEP_TAGS) {
            if (el.getElementsByTagName(tag).getLength() > 0) keep = true;
        }
        o.put("keep", keep);
        if (keep) {
            o.put("text", textOfTags(el, "w:t"));
            return o;
        }
        Element jc = firstChildTag(firstChildTag(el, "w:pPr"), "w:jc");
        o.put("align", jc == null ? "" : jc.getAttribute("w:val"));
        JSONArray runs = new JSONArray();
        for (Node n = el.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (!(n instanceof Element) || !"w:r".equals(((Element) n).getTagName())) continue;
            Element r = (Element) n;
            Element rPr = firstChildTag(r, "w:rPr");
            JSONObject rn = new JSONObject();
            rn.put("t", runText(r));
            rn.put("b", onOff(rPr, "w:b")).put("i", onOff(rPr, "w:i")).put("s", onOff(rPr, "w:strike"));
            rn.put("u", onOff(rPr, "w:u"));
            Element sz = firstChildTag(rPr, "w:sz");
            if (sz != null) {
                try {
                    rn.put("sz", Integer.parseInt(sz.getAttribute("w:val")) / 2.0);
                } catch (NumberFormatException ignored) {
                }
            }
            Element col = firstChildTag(rPr, "w:color");
            if (col != null && !col.getAttribute("w:val").isEmpty() && !"auto".equals(col.getAttribute("w:val"))) {
                rn.put("c", col.getAttribute("w:val"));
            }
            Element rf = firstChildTag(rPr, "w:rFonts");
            if (rf != null && !rf.getAttribute("w:ascii").isEmpty()) rn.put("f", rf.getAttribute("w:ascii"));
            runs.put(rn);
        }
        o.put("runs", runs);
        return o;
    }

    @JavascriptInterface
    public String docReadDocxRich(String path, String uri) {
        try {
            byte[] xml = readZip(readDocBytes(path, uri)).get("word/document.xml");
            if (xml == null) throw new IOException("This is not a Word (.docx) file");
            Element body = (Element) parseXml(xml).getElementsByTagName("w:body").item(0);
            JSONArray blocks = new JSONArray();
            for (Element el : bodyBlocks(body)) blocks.put(richBlock(el));
            return docOk(new JSONObject().put("paras", blocks));
        } catch (Exception e) {
            return docErr(e);
        }
    }

    private static Element buildRPr(Document d, JSONObject rn) {
        Element rPr = d.createElement("w:rPr");
        boolean any = false;
        String f = rn.optString("f", "");
        if (!f.isEmpty()) {
            Element rf = d.createElement("w:rFonts");
            rf.setAttribute("w:ascii", f);
            rf.setAttribute("w:hAnsi", f);
            rf.setAttribute("w:cs", f);
            rPr.appendChild(rf);
            any = true;
        }
        if (rn.optBoolean("b")) { rPr.appendChild(d.createElement("w:b")); any = true; }
        if (rn.optBoolean("i")) { rPr.appendChild(d.createElement("w:i")); any = true; }
        if (rn.optBoolean("s")) { rPr.appendChild(d.createElement("w:strike")); any = true; }
        String c = rn.optString("c", "");
        if (!c.isEmpty()) {
            Element col = d.createElement("w:color");
            col.setAttribute("w:val", c);
            rPr.appendChild(col);
            any = true;
        }
        double sz = rn.optDouble("sz", 0);
        if (sz > 0) {
            String hp = String.valueOf(Math.round(sz * 2));
            Element s = d.createElement("w:sz");
            s.setAttribute("w:val", hp);
            rPr.appendChild(s);
            Element cs = d.createElement("w:szCs");
            cs.setAttribute("w:val", hp);
            rPr.appendChild(cs);
            any = true;
        }
        if (rn.optBoolean("u")) {
            Element u = d.createElement("w:u");
            u.setAttribute("w:val", "single");
            rPr.appendChild(u);
            any = true;
        }
        return any ? rPr : null;
    }

    private static void appendRunText(Document d, Element r, String text) {
        StringBuilder buf = new StringBuilder();
        for (int i = 0; i <= text.length(); i++) {
            boolean end = i == text.length();
            char ch = end ? ' ' : text.charAt(i);
            if (end || ch == '\n' || ch == '\t') {
                if (buf.length() > 0) {
                    Element t = d.createElement("w:t");
                    t.setAttribute("xml:space", "preserve");
                    t.setTextContent(buf.toString());
                    r.appendChild(t);
                    buf.setLength(0);
                }
                if (!end) r.appendChild(d.createElement(ch == '\n' ? "w:br" : "w:tab"));
            } else {
                buf.append(ch);
            }
        }
    }

    private static void rewriteBlock(Document d, Element p, JSONObject en) throws JSONException {
        Element pPr = firstChildTag(p, "w:pPr");
        for (Node c = p.getFirstChild(); c != null; ) {
            Node next = c.getNextSibling();
            if (c != pPr) p.removeChild(c);
            c = next;
        }
        String align = en.optString("align", "");
        if (!align.isEmpty()) {
            if (pPr == null) {
                pPr = d.createElement("w:pPr");
                p.insertBefore(pPr, p.getFirstChild());
            }
            Element jc = firstChildTag(pPr, "w:jc");
            if (jc == null) {
                jc = d.createElement("w:jc");
                Node before = null;
                for (Node n = pPr.getFirstChild(); n != null; n = n.getNextSibling()) {
                    String t = n.getNodeName();
                    if ("w:rPr".equals(t) || "w:sectPr".equals(t) || "w:pPrChange".equals(t)) {
                        before = n;
                        break;
                    }
                }
                pPr.insertBefore(jc, before);
            }
            jc.setAttribute("w:val", align);
        }
        JSONArray runs = en.optJSONArray("runs");
        if (runs == null) return;
        for (int i = 0; i < runs.length(); i++) {
            JSONObject rn = runs.getJSONObject(i);
            Element r = d.createElement("w:r");
            Element rPr = buildRPr(d, rn);
            if (rPr != null) r.appendChild(rPr);
            appendRunText(d, r, rn.optString("t", ""));
            p.appendChild(r);
        }
    }

    @JavascriptInterface
    public String docSaveDocxRich(String path, String uri, String json) {
        try {
            Map<String, byte[]> parts = readZip(readDocBytes(path, uri));
            byte[] xml = parts.get("word/document.xml");
            if (xml == null) throw new IOException("This is not a Word (.docx) file");
            Document d = parseXml(xml);
            Element body = (Element) d.getElementsByTagName("w:body").item(0);
            List<Element> els = bodyBlocks(body);
            JSONArray entries = new JSONObject(json).getJSONArray("paras");
            Element template = null;
            for (Element el : els) {
                if ("w:p".equals(el.getTagName())) template = el;
            }
            Node sectPr = firstChildTag(body, "w:sectPr");
            Set<Element> used = new HashSet<>();
            Element prev = null;
            for (int k = 0; k < entries.length(); k++) {
                JSONObject en = entries.getJSONObject(k);
                int src = en.optInt("src", -1);
                Element el;
                if (src >= 0 && src < els.size()) {
                    el = els.get(src);
                    used.add(el);
                    if (prev != null) body.insertBefore(el, prev.getNextSibling());
                    if (!en.optBoolean("keep", false) && "w:p".equals(el.getTagName())) rewriteBlock(d, el, en);
                } else {
                    el = d.createElement("w:p");
                    if (template != null) {
                        Element tpl = firstChildTag(template, "w:pPr");
                        if (tpl != null) el.appendChild(tpl.cloneNode(true));
                    }
                    rewriteBlock(d, el, en);
                    Node ref = prev != null ? prev.getNextSibling() : (els.isEmpty() ? sectPr : els.get(0));
                    body.insertBefore(el, ref);
                }
                prev = el;
            }
            for (Element el : els) {
                if (!used.contains(el)) body.removeChild(el);
            }
            parts.put("word/document.xml", toXmlBytes(d));
            writeDocBytes(path, writeZip(parts));
            return docOk(new JSONObject());
        } catch (Exception e) {
            return docErr(e);
        }
    }

    // ---------- Word and PDF conversions ----------
    // Word to PDF (save or print) is built from the saved .docx. PDF to Word extracts the text; pages with
    // no selectable text are placed as pictures. PDF to images writes one JPEG per page. Each job runs in the
    // background and reports back through window.onDocJob().

    private interface DocWork {
        void run() throws Exception;
    }

    private static final String NS_W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main";
    private static final String NS_R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships";
    private static final String NS_WP = "http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing";
    private static final String NS_A = "http://schemas.openxmlformats.org/drawingml/2006/main";
    private static final String NS_PIC = "http://schemas.openxmlformats.org/drawingml/2006/picture";
    private static final float PDF_W = 595f, PDF_H = 842f, PDF_M = 56f; // A4 in points
    private static final String CONTENT_TYPES_XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
            + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
            + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
            + "<Default Extension=\"jpg\" ContentType=\"image/jpeg\"/>"
            + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
            + "</Types>";
    private static final String ROOT_RELS_XML = "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
            + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
            + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>"
            + "</Relationships>";

    /** Starts work in the background. The result (or the error) is sent to the page as a job message. */
    private String docStartJob(final String job, final DocWork work) {
        new Thread(() -> {
            try {
                work.run();
            } catch (Throwable t) {
                String msg = t.getMessage() == null ? t.toString() : t.getMessage();
                try {
                    docJobDone(job, new JSONObject().put("ok", false).put("error", msg));
                } catch (JSONException ignored) {
                }
            }
        }).start();
        return docOk(new JSONObject());
    }

    private void docJobDone(String job, JSONObject res) {
        try {
            res.put("job", job);
            activity.evaluate("window.onDocJob && window.onDocJob(" + res + ")");
        } catch (JSONException ignored) {
        }
    }

    /** The folder next to the file, where new files are saved. Needs "All files" access. */
    private static File docDir(String path) throws IOException {
        File dir = path == null || path.isEmpty() ? null : new File(path).getParentFile();
        if (dir == null || !dir.canWrite()) {
            throw new IOException("Allow 'All files' access so the new file can be saved next to this one");
        }
        return dir;
    }

    private static String sourceName(String path, String uri) {
        if (path != null && !path.isEmpty()) return new File(path).getName();
        String seg = Uri.parse(uri).getLastPathSegment();
        return seg == null ? "document" : seg;
    }

    private static String baseName(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** A name that is not taken yet: "name.ext", then "name (1).ext", and so on. */
    private static File uniqueFile(File dir, String base, String ext) {
        File f = new File(dir, base + ext);
        for (int n = 1; f.exists(); n++) f = new File(dir, base + " (" + n + ")" + ext);
        return f;
    }

    /** The PDF as a file. Uses the original when it can be read, otherwise a copy in the app's cache. */
    private File pdfSource(String path, String uri) throws IOException {
        if (path != null && !path.isEmpty() && new File(path).canRead()) return new File(path);
        File dir = new File(activity.getCacheDir(), "pdf-src");
        dir.mkdirs();
        File f = new File(dir, "source.pdf");
        try (InputStream in = activity.getContentResolver().openInputStream(Uri.parse(uri))) {
            if (in == null) throw new IOException("This file cannot be opened");
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(readStream(in));
            }
        }
        return f;
    }

    private static final class PdfPages {
        final PdfDocument doc = new PdfDocument();
        PdfDocument.Page page;
        Canvas canvas;
        int count;
        float y;

        void newPage() {
            if (page != null) doc.finishPage(page);
            count++;
            page = doc.startPage(new PdfDocument.PageInfo.Builder(Math.round(PDF_W), Math.round(PDF_H), count).create());
            canvas = page.getCanvas();
            y = PDF_M;
        }

        void room(float h) {
            if (page == null || y + h > PDF_H - PDF_M) newPage();
        }

        void finish(File f) throws IOException {
            if (page != null) {
                doc.finishPage(page);
                page = null;
            }
            try (FileOutputStream fos = new FileOutputStream(f)) {
                doc.writeTo(fos);
            }
            doc.close();
        }
    }

    /** Draws a layout line by line, so a line is never cut between two pages. */
    private static void drawLines(PdfPages out, Layout layout) {
        for (int i = 0; i < layout.getLineCount(); i++) {
            float top = layout.getLineTop(i);
            float h = layout.getLineBottom(i) - top;
            out.room(h);
            out.canvas.save();
            out.canvas.clipRect(PDF_M, out.y, PDF_W - PDF_M, out.y + h);
            out.canvas.translate(PDF_M, out.y - top);
            layout.draw(out.canvas);
            out.canvas.restore();
            out.y += h;
        }
    }

    private static void drawText(PdfPages out, CharSequence text, Layout.Alignment align) {
        TextPaint paint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(11f);
        paint.setColor(Color.BLACK);
        CharSequence t = text.length() == 0 ? " " : text;
        StaticLayout layout = StaticLayout.Builder.obtain(t, 0, t.length(), paint, Math.round(PDF_W - 2 * PDF_M))
                .setAlignment(align)
                .setIncludePad(false)
                .build();
        drawLines(out, layout);
        out.y += 6f;
    }

    private static Layout.Alignment pdfAlign(String a) {
        if ("center".equals(a)) return Layout.Alignment.ALIGN_CENTER;
        if ("right".equals(a)) return Layout.Alignment.ALIGN_OPPOSITE;
        return Layout.Alignment.ALIGN_NORMAL;
    }

    /** Bold, italic, underline, strike, size, colour and font of each run, as spans. */
    private static CharSequence richSpans(JSONArray runs) throws JSONException {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        int flags = Spanned.SPAN_EXCLUSIVE_EXCLUSIVE;
        for (int i = 0; i < runs.length(); i++) {
            JSONObject r = runs.getJSONObject(i);
            String t = r.optString("t", "");
            if (t.isEmpty()) continue;
            int s = sb.length();
            sb.append(t);
            int e = sb.length();
            boolean b = r.optBoolean("b"), it = r.optBoolean("i");
            if (b || it) {
                sb.setSpan(new StyleSpan(b && it ? Typeface.BOLD_ITALIC : (b ? Typeface.BOLD : Typeface.ITALIC)), s, e, flags);
            }
            if (r.optBoolean("u")) sb.setSpan(new UnderlineSpan(), s, e, flags);
            if (r.optBoolean("s")) sb.setSpan(new StrikethroughSpan(), s, e, flags);
            if (r.has("sz")) sb.setSpan(new AbsoluteSizeSpan(Math.max(6, Math.round((float) r.getDouble("sz")))), s, e, flags);
            String c = r.optString("c", "");
            if (c.length() == 6) {
                try {
                    sb.setSpan(new ForegroundColorSpan(Color.parseColor("#" + c)), s, e, flags);
                } catch (IllegalArgumentException ignored) {
                }
            }
            String f = r.optString("f", "");
            if (!f.isEmpty()) sb.setSpan(new TypefaceSpan(f), s, e, flags);
        }
        return sb;
    }

    private static List<String> tableLines(Element tbl) {
        List<String> out = new ArrayList<>();
        NodeList rows = tbl.getElementsByTagName("w:tr");
        for (int i = 0; i < rows.getLength(); i++) {
            NodeList cells = ((Element) rows.item(i)).getElementsByTagName("w:tc");
            StringBuilder sb = new StringBuilder();
            for (int c = 0; c < cells.getLength(); c++) {
                if (c > 0) sb.append(" | ");
                sb.append(textOfTags((Element) cells.item(c), "w:t"));
            }
            out.add(sb.toString());
        }
        return out;
    }

    private static void drawPicture(PdfPages out, byte[] img, float wantW, float wantH) {
        Bitmap bmp = BitmapFactory.decodeByteArray(img, 0, img.length);
        if (bmp == null) return;
        if (wantW <= 0 || wantH <= 0) {
            wantW = bmp.getWidth() * 0.75f;
            wantH = bmp.getHeight() * 0.75f;
        }
        float maxW = PDF_W - 2 * PDF_M, maxH = PDF_H - 2 * PDF_M;
        float scale = Math.min(1f, Math.min(maxW / wantW, maxH / wantH));
        float dw = wantW * scale, dh = wantH * scale;
        out.room(dh);
        out.canvas.drawBitmap(bmp, null, new RectF(PDF_M, out.y, PDF_M + dw, out.y + dh), null);
        out.y += dh + 6f;
        bmp.recycle();
    }

    private static Map<String, String> relTargets(Map<String, byte[]> parts) throws Exception {
        Map<String, String> m = new HashMap<>();
        byte[] x = parts.get("word/_rels/document.xml.rels");
        if (x == null) return m;
        NodeList rs = parseXml(x).getElementsByTagName("Relationship");
        for (int i = 0; i < rs.getLength(); i++) {
            Element r = (Element) rs.item(i);
            m.put(r.getAttribute("Id"), r.getAttribute("Target"));
        }
        return m;
    }

    private static void drawParagraphImages(PdfPages out, Element p, Map<String, byte[]> parts, Map<String, String> rels) {
        NodeList blips = p.getElementsByTagName("a:blip");
        NodeList extents = p.getElementsByTagName("wp:extent");
        for (int i = 0; i < blips.getLength(); i++) {
            String target = rels.get(((Element) blips.item(i)).getAttribute("r:embed"));
            if (target == null) continue;
            byte[] img = parts.get(target.startsWith("/") ? target.substring(1) : "word/" + target);
            if (img == null) continue;
            float w = 0, h = 0;
            if (i < extents.getLength()) {
                try {
                    Element ext = (Element) extents.item(i);
                    w = Long.parseLong(ext.getAttribute("cx")) / 12700f;
                    h = Long.parseLong(ext.getAttribute("cy")) / 12700f;
                } catch (NumberFormatException ignored) {
                }
            }
            drawPicture(out, img, w, h);
        }
    }

    /** Word (.docx) to PDF, read from the saved file. */
    private static void docxToPdfFile(byte[] docx, File out) throws Exception {
        Map<String, byte[]> parts = readZip(docx);
        byte[] xml = parts.get("word/document.xml");
        if (xml == null) throw new IOException("This is not a Word (.docx) file");
        Element body = (Element) parseXml(xml).getElementsByTagName("w:body").item(0);
        Map<String, String> rels = relTargets(parts);
        PdfPages pdf = new PdfPages();
        pdf.newPage();
        for (Element el : bodyBlocks(body)) {
            if ("w:tbl".equals(el.getTagName())) {
                for (String line : tableLines(el)) drawText(pdf, line, Layout.Alignment.ALIGN_NORMAL);
                continue;
            }
            JSONObject b = richBlock(el);
            if (b.optBoolean("keep")) {
                String t = b.optString("text", "");
                if (!t.isEmpty()) drawText(pdf, t, Layout.Alignment.ALIGN_NORMAL);
                drawParagraphImages(pdf, el, parts, rels);
                continue;
            }
            drawText(pdf, richSpans(b.getJSONArray("runs")), pdfAlign(b.optString("align", "")));
        }
        pdf.finish(out);
    }

    private void printPdf(final File pdf, final String name) {
        activity.runOnUiThread(() -> {
            PrintManager pm = (PrintManager) activity.getSystemService(Context.PRINT_SERVICE);
            if (pm == null) return;
            pm.print(name, new PrintDocumentAdapter() {
                @Override
                public void onLayout(PrintAttributes oldAttributes, PrintAttributes newAttributes,
                                     CancellationSignal cancellationSignal, LayoutResultCallback callback, Bundle extras) {
                    if (cancellationSignal.isCanceled()) {
                        callback.onLayoutCancelled();
                        return;
                    }
                    callback.onLayoutFinished(new PrintDocumentInfo.Builder(name)
                            .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                            .setPageCount(PrintDocumentInfo.PAGE_COUNT_UNKNOWN)
                            .build(), true);
                }

                @Override
                public void onWrite(PageRange[] pages, ParcelFileDescriptor destination,
                                    CancellationSignal cancellationSignal, WriteResultCallback callback) {
                    try (FileInputStream in = new FileInputStream(pdf);
                         FileOutputStream out = new FileOutputStream(destination.getFileDescriptor())) {
                        out.write(readStream(in));
                        callback.onWriteFinished(new PageRange[]{PageRange.ALL_PAGES});
                    } catch (IOException e) {
                        callback.onWriteFailed(e.getMessage());
                    }
                }
            }, new PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build());
        });
    }

    /** Adds the file to the media library, then opens the share sheet for it. */
    private void scanAndShare(final File f, final String mime) {
        MediaScannerConnection.scanFile(activity, new String[]{f.getAbsolutePath()}, new String[]{mime},
                (scannedPath, scannedUri) -> activity.runOnUiThread(() -> {
                    Uri shareUri = scannedUri;
                    if (shareUri == null || "file".equals(shareUri.getScheme())) {
                        shareUri = shareableUri(Uri.fromFile(f).toString(), f.getAbsolutePath());
                    }
                    Intent send = new Intent(Intent.ACTION_SEND);
                    send.setType(mime);
                    send.putExtra(Intent.EXTRA_STREAM, shareUri);
                    send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    activity.startActivity(Intent.createChooser(send, "Share PDF"));
                }));
    }

    @JavascriptInterface
    public String docExportPdf(final String path, final String uri) {
        return docStartJob("pdf", () -> {
            File dir = docDir(path);
            File out = uniqueFile(dir, baseName(sourceName(path, uri)), ".pdf");
            docxToPdfFile(readDocBytes(path, uri), out);
            docJobDone("pdf", new JSONObject().put("ok", true).put("name", out.getName()));
            scanAndShare(out, "application/pdf");
        });
    }

    @JavascriptInterface
    public String docPrint(final String path, final String uri) {
        return docStartJob("print", () -> {
            File dir = new File(activity.getCacheDir(), "print");
            dir.mkdirs();
            String name = baseName(sourceName(path, uri)) + ".pdf";
            File out = new File(dir, name);
            docxToPdfFile(readDocBytes(path, uri), out);
            printPdf(out, name);
            docJobDone("print", new JSONObject().put("ok", true));
        });
    }

    private static byte[] renderPageJpeg(PdfRenderer renderer, int index, int width) throws IOException {
        PdfRenderer.Page page = renderer.openPage(index);
        try {
            float scale = width / (float) page.getWidth();
            Bitmap bmp = Bitmap.createBitmap(Math.round(page.getWidth() * scale),
                    Math.round(page.getHeight() * scale), Bitmap.Config.ARGB_8888);
            bmp.eraseColor(Color.WHITE);
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            bmp.compress(Bitmap.CompressFormat.JPEG, 85, bos);
            bmp.recycle();
            return bos.toByteArray();
        } finally {
            page.close();
        }
    }

    private static void addPageBreak(Document d, Element body) {
        Element p = d.createElement("w:p");
        Element r = d.createElement("w:r");
        Element br = d.createElement("w:br");
        br.setAttribute("w:type", "page");
        r.appendChild(br);
        p.appendChild(r);
        body.appendChild(p);
    }

    private static void addParagraph(Document d, Element body, StringBuilder text) {
        if (text.length() == 0) return;
        String clean = text.toString().replaceAll("[\\x00-\\x08\\x0B\\x0C\\x0E-\\x1F]", "");
        Element p = d.createElement("w:p");
        Element r = d.createElement("w:r");
        Element t = d.createElement("w:t");
        t.setAttribute("xml:space", "preserve");
        t.setTextContent(clean);
        r.appendChild(t);
        p.appendChild(r);
        body.appendChild(p);
        text.setLength(0);
    }

    /** One paragraph per line of the page; a line ending in a hyphen joins the next one. */
    private static void addTextParagraphs(Document d, Element body, String text) {
        StringBuilder para = new StringBuilder();
        boolean joinNext = false;
        for (String line : text.split("\\r?\\n")) {
            String ln = line.trim();
            if (ln.isEmpty()) {
                addParagraph(d, body, para);
                joinNext = false;
                continue;
            }
            if (!joinNext) addParagraph(d, body, para);
            para.append(ln);
            joinNext = ln.endsWith("-") && ln.length() > 1;
            if (joinNext) para.setLength(para.length() - 1);
        }
        addParagraph(d, body, para);
    }

    /** Page size (A4) and margins for the Word file. */
    private static void addPageSetup(Document d, Element body, int margin) {
        Element sp = d.createElement("w:sectPr");
        Element sz = d.createElement("w:pgSz");
        sz.setAttribute("w:w", "11906");
        sz.setAttribute("w:h", "16838");
        sp.appendChild(sz);
        Element mar = d.createElement("w:pgMar");
        mar.setAttribute("w:top", String.valueOf(margin));
        mar.setAttribute("w:right", String.valueOf(margin));
        mar.setAttribute("w:bottom", String.valueOf(margin));
        mar.setAttribute("w:left", String.valueOf(margin));
        mar.setAttribute("w:header", "0");
        mar.setAttribute("w:footer", "0");
        mar.setAttribute("w:gutter", "0");
        sp.appendChild(mar);
        body.appendChild(sp);
    }

    /** A page picture, width cx EMU. newPage starts it on a new Word page. */
    private static void addImageParagraph(Document d, Element body, String rid, int n, int pxW, int pxH,
                                          long cx, boolean center, boolean newPage) {
        long cy = Math.round(cx * (pxH / (double) pxW));
        Element p = d.createElement("w:p");
        Element pPr = d.createElement("w:pPr");
        if (newPage) pPr.appendChild(d.createElement("w:pageBreakBefore"));
        Element spacing = d.createElement("w:spacing");
        spacing.setAttribute("w:before", "0");
        spacing.setAttribute("w:after", "0");
        pPr.appendChild(spacing);
        if (center) {
            Element jc = d.createElement("w:jc");
            jc.setAttribute("w:val", "center");
            pPr.appendChild(jc);
        }
        p.appendChild(pPr);
        Element r = d.createElement("w:r");
        p.appendChild(r);
        body.appendChild(p);
        Element drawing = d.createElement("w:drawing");
        r.appendChild(drawing);
        Element inline = d.createElement("wp:inline");
        drawing.appendChild(inline);
        Element extent = d.createElement("wp:extent");
        extent.setAttribute("cx", String.valueOf(cx));
        extent.setAttribute("cy", String.valueOf(cy));
        inline.appendChild(extent);
        Element docPr = d.createElement("wp:docPr");
        docPr.setAttribute("id", String.valueOf(n));
        docPr.setAttribute("name", "Page " + n);
        inline.appendChild(docPr);
        Element graphic = d.createElement("a:graphic");
        inline.appendChild(graphic);
        Element data = d.createElement("a:graphicData");
        data.setAttribute("uri", NS_PIC);
        graphic.appendChild(data);
        Element pic = d.createElement("pic:pic");
        data.appendChild(pic);
        Element nv = d.createElement("pic:nvPicPr");
        pic.appendChild(nv);
        Element cNv = d.createElement("pic:cNvPr");
        cNv.setAttribute("id", String.valueOf(n));
        cNv.setAttribute("name", "page" + n + ".jpg");
        nv.appendChild(cNv);
        nv.appendChild(d.createElement("pic:cNvPicPr"));
        Element fill = d.createElement("pic:blipFill");
        pic.appendChild(fill);
        Element blip = d.createElement("a:blip");
        blip.setAttribute("r:embed", rid);
        fill.appendChild(blip);
        Element stretch = d.createElement("a:stretch");
        fill.appendChild(stretch);
        stretch.appendChild(d.createElement("a:fillRect"));
        Element spPr = d.createElement("pic:spPr");
        pic.appendChild(spPr);
        Element xfrm = d.createElement("a:xfrm");
        spPr.appendChild(xfrm);
        Element off = d.createElement("a:off");
        off.setAttribute("x", "0");
        off.setAttribute("y", "0");
        xfrm.appendChild(off);
        Element ext = d.createElement("a:ext");
        ext.setAttribute("cx", String.valueOf(cx));
        ext.setAttribute("cy", String.valueOf(cy));
        xfrm.appendChild(ext);
        Element geom = d.createElement("a:prstGeom");
        geom.setAttribute("prst", "rect");
        spPr.appendChild(geom);
        geom.appendChild(d.createElement("a:avLst"));
    }

    private static final int PAGE_MARGIN = 360; // 0.25 inch, in twips

    private static Bitmap renderPageBitmap(PdfRenderer renderer, int index, int width) throws IOException {
        PdfRenderer.Page page = renderer.openPage(index);
        try {
            float scale = width / (float) page.getWidth();
            Bitmap bmp = Bitmap.createBitmap(Math.round(page.getWidth() * scale),
                    Math.round(page.getHeight() * scale), Bitmap.Config.ARGB_8888);
            bmp.eraseColor(Color.WHITE);
            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT);
            return bmp;
        } finally {
            page.close();
        }
    }

    /** A word on a page, in points on an A4 page. */
    private static final class PWord {
        final double left;
        double right;
        String text;
        boolean bold;

        PWord(double left, double right, String text, boolean bold) {
            this.left = left;
            this.right = right;
            this.text = text;
            this.bold = bold;
        }
    }

    /** A line on a page: its top, height, font size (points) and words. */
    private static final class PLine {
        double top, height, fontPt;
        final List<PWord> words = new ArrayList<>();
    }

    private static Element textRun(Document d, String text, int halfPoints, boolean bold) {
        Element r = d.createElement("w:r");
        Element rPr = d.createElement("w:rPr");
        if (bold) rPr.appendChild(d.createElement("w:b"));
        Element s1 = d.createElement("w:sz");
        s1.setAttribute("w:val", String.valueOf(halfPoints));
        rPr.appendChild(s1);
        Element s2 = d.createElement("w:szCs");
        s2.setAttribute("w:val", String.valueOf(halfPoints));
        rPr.appendChild(s2);
        r.appendChild(rPr);
        Element t = d.createElement("w:t");
        t.setAttribute("xml:space", "preserve");
        t.setTextContent(text);
        r.appendChild(t);
        return r;
    }

    private static Element tabRun(Document d) {
        Element r = d.createElement("w:r");
        r.appendChild(d.createElement("w:tab"));
        return r;
    }

    private static boolean isBold(TextPosition g) {
        try {
            String n = g.getFont() == null ? null : g.getFont().getName();
            return n != null && n.toLowerCase(Locale.ROOT).contains("bold");
        } catch (Exception e) {
            return false;
        }
    }

    /** The page's own text: each word with its position, size and bold, in points on an A4 page.
     *  Empty when the page has no text (a scan). */
    private static List<PLine> digitalLines(PDDocument pdf, int page) throws IOException {
        final List<TextPosition> glyphs = new ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void processTextPosition(TextPosition text) {
                glyphs.add(text);
            }
        };
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        stripper.getText(pdf);
        List<PLine> out = new ArrayList<>();
        if (glyphs.isEmpty()) return out;
        double scale = 595.0 / pdf.getPage(page - 1).getMediaBox().getWidth();
        glyphs.sort((a, b) -> Float.compare(a.getYDirAdj(), b.getYDirAdj()));
        List<List<TextPosition>> rows = new ArrayList<>();
        for (TextPosition g : glyphs) {
            List<TextPosition> cur = rows.isEmpty() ? null : rows.get(rows.size() - 1);
            if (cur == null || Math.abs(g.getYDirAdj() - cur.get(0).getYDirAdj()) > cur.get(0).getFontSizeInPt() * 0.5f) {
                cur = new ArrayList<>();
                rows.add(cur);
            }
            cur.add(g);
        }
        for (List<TextPosition> row : rows) {
            row.sort((a, b) -> Float.compare(a.getXDirAdj(), b.getXDirAdj()));
            float size = row.get(0).getFontSizeInPt();
            PLine line = new PLine();
            line.fontPt = Math.max(1, size * scale);
            line.top = (row.get(0).getYDirAdj() - size * 0.8) * scale;
            line.height = size * scale;
            PWord word = null;
            for (TextPosition g : row) {
                String ch = g.getUnicode();
                if (ch == null || ch.isEmpty()) continue;
                double x = g.getXDirAdj() * scale;
                double right = x + g.getWidthDirAdj() * scale;
                boolean bold = isBold(g);
                if (ch.trim().isEmpty()) {
                    if (word != null) {
                        word.text += " ";
                        word.right = right;
                    }
                    continue;
                }
                if (word == null || x - word.right > g.getFontSizeInPt() * scale * 0.25) {
                    word = new PWord(x, right, "", bold);
                    line.words.add(word);
                }
                word.text += ch;
                word.right = right;
                word.bold |= bold;
            }
            for (PWord w : line.words) w.text = w.text.trim();
            if (!line.words.isEmpty()) out.add(line);
        }
        return out;
    }

    /** Lays the lines of one page out as Word paragraphs: each line keeps its place (tab stops for columns),
     *  its size and its gap from the line above. */
    private static void layoutLines(Document d, Element body, List<PLine> lines, boolean newPage) {
        lines.sort((a, b) -> Double.compare(a.top, b.top));
        double prevBottom = 0;
        boolean first = true;
        for (PLine line : lines) {
            if (line.words.isEmpty()) continue;
            line.words.sort((a, b) -> Double.compare(a.left, b.left));
            double gapPt = Math.max(0, line.top - prevBottom);
            prevBottom = line.top + line.height;
            int half = (int) Math.max(12, Math.min(80, Math.round(line.fontPt * 2)));
            List<Element> runs = new ArrayList<>();
            TreeSet<Integer> stops = new TreeSet<>();
            double prevRight = -1;
            for (PWord w : line.words) {
                int x = (int) Math.round(w.left * 20) - PAGE_MARGIN;
                if (prevRight < 0) {
                    if (x > 0) {
                        runs.add(tabRun(d));
                        stops.add(x);
                    }
                } else if (w.left - prevRight > line.fontPt * 0.8 && x > 0) {
                    runs.add(tabRun(d));
                    stops.add(x);
                } else {
                    runs.add(textRun(d, " ", half, false));
                }
                runs.add(textRun(d, w.text, half, w.bold));
                prevRight = w.right;
            }
            Element p = d.createElement("w:p");
            Element pPr = d.createElement("w:pPr");
            if (first && newPage) pPr.appendChild(d.createElement("w:pageBreakBefore"));
            first = false;
            if (!stops.isEmpty()) {
                Element tabs = d.createElement("w:tabs");
                for (int s : stops) {
                    Element tab = d.createElement("w:tab");
                    tab.setAttribute("w:val", "left");
                    tab.setAttribute("w:pos", String.valueOf(s));
                    tabs.appendChild(tab);
                }
                pPr.appendChild(tabs);
            }
            Element spacing = d.createElement("w:spacing");
            spacing.setAttribute("w:before", String.valueOf(Math.min(6000, Math.round(gapPt * 20))));
            spacing.setAttribute("w:after", "0");
            spacing.setAttribute("w:line", "240");
            spacing.setAttribute("w:lineRule", "auto");
            pPr.appendChild(spacing);
            p.appendChild(pPr);
            for (Element r : runs) p.appendChild(r);
            body.appendChild(p);
        }
        if (first) {
            // no text on this page: keep the page break so the next page still starts on a new page
            Element p = d.createElement("w:p");
            if (newPage) {
                Element pPr = d.createElement("w:pPr");
                pPr.appendChild(d.createElement("w:pageBreakBefore"));
                p.appendChild(pPr);
            }
            body.appendChild(p);
        }
    }

    /** PDF to Word. Same look: each page is a picture, so it matches the PDF. Editable: the text is extracted
     *  page by page; a page with no text is kept as a picture. */
    private void pdfToDocxFile(File src, File out, boolean sameLook) throws Exception {
        PDFBoxResourceLoader.init(activity.getApplicationContext());
        Map<String, byte[]> parts = new LinkedHashMap<>();
        Document d = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        Element root = d.createElement("w:document");
        root.setAttribute("xmlns:w", NS_W);
        root.setAttribute("xmlns:r", NS_R);
        root.setAttribute("xmlns:wp", NS_WP);
        root.setAttribute("xmlns:a", NS_A);
        root.setAttribute("xmlns:pic", NS_PIC);
        d.appendChild(root);
        Element body = d.createElement("w:body");
        root.appendChild(body);
        StringBuilder rels = new StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">");
        // Same look: the page picture fills 98% of the A4 width, with no margins
        // Editable: the text width inside 2 cm margins
        long pictureEmu = sameLook ? Math.round(11906L * 635 * 0.98) : Math.round((11906 - 2 * 1134) * 635d);
        int margin = sameLook ? PAGE_MARGIN : 1134;
        int images = 0;
        try (PDDocument pdf = PDDocument.load(src);
             ParcelFileDescriptor pfd = ParcelFileDescriptor.open(src, ParcelFileDescriptor.MODE_READ_ONLY)) {
            PdfRenderer renderer = new PdfRenderer(pfd);
            try {
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setSortByPosition(true);
                int pages = pdf.getNumberOfPages();
                for (int i = 1; i <= pages; i++) {
                    String text = "";
                    if (!sameLook) {
                        stripper.setStartPage(i);
                        stripper.setEndPage(i);
                        text = stripper.getText(pdf);
                    }
                    if (sameLook) {
                        // Text already in the PDF keeps its own size and position; pages with no text become a picture
                        List<PLine> lines = digitalLines(pdf, i);
                        if (!lines.isEmpty()) {
                            layoutLines(d, body, lines, i > 1);
                            continue;
                        }
                    }
                    if (text == null || text.trim().isEmpty()) {
                        byte[] jpg = renderPageJpeg(renderer, i - 1, 1240);
                        BitmapFactory.Options o = new BitmapFactory.Options();
                        o.inJustDecodeBounds = true;
                        BitmapFactory.decodeByteArray(jpg, 0, jpg.length, o);
                        images++;
                        String rid = "rIdPage" + images;
                        parts.put("word/media/page" + images + ".jpg", jpg);
                        rels.append("<Relationship Id=\"" + rid + "\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" Target=\"media/page" + images + ".jpg\"/>");
                        addImageParagraph(d, body, rid, images, o.outWidth, o.outHeight, pictureEmu, sameLook, i > 1 && sameLook);
                    } else {
                        if (i > 1) addPageBreak(d, body);
                        addTextParagraphs(d, body, text);
                    }
                }
            } finally {
                renderer.close();
            }
        }
        rels.append("</Relationships>");
        addPageSetup(d, body, margin);
        Map<String, byte[]> all = new LinkedHashMap<>();
        all.put("[Content_Types].xml", CONTENT_TYPES_XML.getBytes(StandardCharsets.UTF_8));
        all.put("_rels/.rels", ROOT_RELS_XML.getBytes(StandardCharsets.UTF_8));
        all.put("word/_rels/document.xml.rels", rels.toString().getBytes(StandardCharsets.UTF_8));
        all.put("word/document.xml", toXmlBytes(d));
        all.putAll(parts);
        try (FileOutputStream fos = new FileOutputStream(out)) {
            fos.write(writeZip(all));
        }
    }

    @JavascriptInterface
    public String docPrintPdf(final String path, final String uri) {
        return docStartJob("print", () -> {
            File src = pdfSource(path, uri);
            printPdf(src, sourceName(path, uri));
            docJobDone("print", new JSONObject().put("ok", true));
        });
    }

    // ---------- PowerPoint (.pptx): slides drawn as they are in the file (theme colours, pictures, text), view only ----------

    @JavascriptInterface
    public String pptxModel(final String path, final String uri) {
        try {
            byte[] data = readDocBytes(path, uri);
            if (data.length < 2 || data[0] != 'P' || data[1] != 'K') {
                throw new IOException("Old .ppt files are not supported. Save the file as .pptx");
            }
            return pptxToModel(data).toString();
        } catch (Exception e) {
            String msg = e.getMessage() == null ? "could not be read" : e.getMessage();
            return "{\"ok\":false,\"error\":" + JSONObject.quote(msg) + "}";
        }
    }

    /** Theme, colour mapping and master background of the presentation, shared by its slides. */
    private static final class PptCtx {
        final Map<String, byte[]> parts;
        final Map<String, String> scheme = new HashMap<>();
        final Map<String, String> clrMap = new HashMap<>();
        String majorFont = "";
        String minorFont = "";
        String masterBg = null;
        String slidePath = "";
        Map<String, String> rels = new HashMap<>();

        PptCtx(Map<String, byte[]> parts) {
            this.parts = parts;
        }
    }

    /** Maps a child coordinate to the slide's coordinate (EMU): x' = ox + kx * x. */
    private static final class Xf {
        final double ox, oy, kx, ky;

        Xf(double ox, double oy, double kx, double ky) {
            this.ox = ox;
            this.oy = oy;
            this.kx = kx;
            this.ky = ky;
        }
    }

    private static final Xf IDENTITY = new Xf(0, 0, 1, 1);

    private static Xf compose(Xf parent, Xf local) {
        return new Xf(parent.ox + parent.kx * local.ox, parent.oy + parent.ky * local.oy,
                parent.kx * local.kx, parent.ky * local.ky);
    }

    private static JSONObject pptxToModel(byte[] pptx) throws Exception {
        Map<String, byte[]> parts = readZip(pptx);
        byte[] pres = parts.get("ppt/presentation.xml");
        if (pres == null) throw new IOException("This is not a PowerPoint (.pptx) file");
        Element sz = firstTag(parseXml(pres).getDocumentElement(), "p:sldSz");
        double w = sz == null ? 960 : Double.parseDouble(sz.getAttribute("cx")) / 12700.0;
        double h = sz == null ? 540 : Double.parseDouble(sz.getAttribute("cy")) / 12700.0;

        PptCtx ctx = new PptCtx(parts);
        loadTheme(ctx);
        loadMaster(ctx);
        List<String> slideParts = new ArrayList<>();
        for (String k : parts.keySet()) {
            if (k.matches("ppt/slides/slide\\d+\\.xml")) slideParts.add(k);
        }
        if (slideParts.isEmpty()) throw new IOException("No slides found in this file");
        Collections.sort(slideParts, (x, y) -> Integer.compare(slideNumber(x), slideNumber(y)));

        JSONArray slides = new JSONArray();
        for (String part : slideParts) {
            ctx.slidePath = part;
            ctx.rels = slideRelTargets(parts, part);
            Element root = parseXml(parts.get(part)).getDocumentElement();
            String bg = background(root, ctx);
            if (bg == null) bg = ctx.masterBg;
            JSONArray shapes = new JSONArray();
            Element tree = firstTag(root, "p:spTree");
            if (tree != null) collectShapes(tree, IDENTITY, ctx, shapes);
            slides.put(new JSONObject().put("bg", bg == null ? "#ffffff" : bg).put("shapes", shapes));
        }
        return new JSONObject().put("ok", true).put("w", w).put("h", h).put("slides", slides);
    }

    private static void loadTheme(PptCtx ctx) throws Exception {
        byte[] x = ctx.parts.get("ppt/theme/theme1.xml");
        if (x == null) return;
        Element root = parseXml(x).getDocumentElement();
        Element cs = firstTag(root, "a:clrScheme");
        if (cs != null) {
            for (Element c : childElements(cs)) {
                String name = c.getTagName().replace("a:", "");
                Element v = firstTag(c, "a:srgbClr");
                Element sys = firstTag(c, "a:sysClr");
                if (v != null) ctx.scheme.put(name, "#" + v.getAttribute("val"));
                else if (sys != null) ctx.scheme.put(name, "#" + sys.getAttribute("lastClr"));
            }
        }
        Element fs = firstTag(root, "a:fontScheme");
        if (fs != null) {
            ctx.majorFont = latinOf(firstTag(fs, "a:majorFont"));
            ctx.minorFont = latinOf(firstTag(fs, "a:minorFont"));
        }
    }

    private static void loadMaster(PptCtx ctx) throws Exception {
        ctx.clrMap.put("bg1", "lt1");
        ctx.clrMap.put("tx1", "dk1");
        ctx.clrMap.put("bg2", "lt2");
        ctx.clrMap.put("tx2", "dk2");
        byte[] x = ctx.parts.get("ppt/slideMasters/slideMaster1.xml");
        if (x == null) return;
        Element root = parseXml(x).getDocumentElement();
        Element cm = firstTag(root, "p:clrMap");
        if (cm != null) {
            for (String k : new String[]{"bg1", "tx1", "bg2", "tx2"}) {
                if (cm.hasAttribute(k)) ctx.clrMap.put(k, cm.getAttribute(k));
            }
        }
        ctx.masterBg = background(root, ctx);
    }

    private static String latinOf(Element font) {
        Element latin = font == null ? null : firstTag(font, "a:latin");
        return latin == null ? "" : latin.getAttribute("typeface");
    }

    private static String fontName(String typeface, PptCtx ctx) {
        if ("+mn-lt".equals(typeface)) return ctx.minorFont;
        if ("+mj-lt".equals(typeface)) return ctx.majorFont;
        return typeface;
    }

    private static String background(Element root, PptCtx ctx) {
        Element bg = firstTag(root, "p:bg");
        if (bg == null) return null;
        Element clr = firstTag(bg, "a:srgbClr");
        if (clr == null) clr = firstTag(bg, "a:schemeClr");
        return resolveColor(clr, ctx);
    }

    private static String schemeHex(String name, PptCtx ctx) {
        String hex = ctx.scheme.get(ctx.clrMap.getOrDefault(name, name));
        return hex == null ? "#000000" : hex;
    }

    /** A colour element (srgbClr or schemeClr) as #rrggbb, with PowerPoint's lumMod / lumOff applied. */
    private static String resolveColor(Element clr, PptCtx ctx) {
        if (clr == null) return null;
        String hex;
        if ("a:srgbClr".equals(clr.getTagName())) {
            hex = "#" + clr.getAttribute("val");
        } else {
            String name = clr.getAttribute("val");
            hex = ctx.scheme.get(ctx.clrMap.getOrDefault(name, name));
            if (hex == null) return null;
        }
        float[] hsl = null;
        for (Element m : childElements(clr)) {
            boolean mod = "a:lumMod".equals(m.getTagName());
            boolean off = "a:lumOff".equals(m.getTagName());
            if (!mod && !off) continue;
            if (hsl == null) hsl = rgbToHsl(hex);
            float v = Float.parseFloat(m.getAttribute("val")) / 100000f;
            hsl[2] = mod ? hsl[2] * v : hsl[2] + v;
        }
        if (hsl == null) return hex;
        return hslToHex(hsl[0], hsl[1], Math.max(0f, Math.min(1f, hsl[2])));
    }

    private static float[] rgbToHsl(String hex) {
        float r = Integer.parseInt(hex.substring(1, 3), 16) / 255f;
        float g = Integer.parseInt(hex.substring(3, 5), 16) / 255f;
        float b = Integer.parseInt(hex.substring(5, 7), 16) / 255f;
        float max = Math.max(r, Math.max(g, b));
        float min = Math.min(r, Math.min(g, b));
        float l = (max + min) / 2f;
        float s = 0f;
        float hue = 0f;
        float d = max - min;
        if (d > 0f) {
            s = l > 0.5f ? d / (2f - max - min) : d / (max + min);
            if (max == r) hue = (g - b) / d + (g < b ? 6f : 0f);
            else if (max == g) hue = (b - r) / d + 2f;
            else hue = (r - g) / d + 4f;
            hue /= 6f;
        }
        return new float[]{hue, s, l};
    }

    private static String hslToHex(float h, float s, float l) {
        float r = l;
        float g = l;
        float b = l;
        if (s > 0f) {
            float q = l < 0.5f ? l * (1f + s) : l + s - l * s;
            float p = 2f * l - q;
            r = hueToRgb(p, q, h + 1f / 3f);
            g = hueToRgb(p, q, h);
            b = hueToRgb(p, q, h - 1f / 3f);
        }
        return String.format(Locale.ROOT, "#%02x%02x%02x", Math.round(r * 255f), Math.round(g * 255f), Math.round(b * 255f));
    }

    private static float hueToRgb(float p, float q, float t) {
        if (t < 0f) t += 1f;
        if (t > 1f) t -= 1f;
        if (t < 1f / 6f) return p + (q - p) * 6f * t;
        if (t < 1f / 2f) return q;
        if (t < 2f / 3f) return p + (q - p) * (2f / 3f - t) * 6f;
        return p;
    }

    private static void collectShapes(Element parent, Xf xf, PptCtx ctx, JSONArray out) throws Exception {
        for (Element el : childElements(parent)) {
            String t = el.getTagName();
            if ("p:sp".equals(t)) {
                addShape(el, xf, ctx, out);
            } else if ("p:pic".equals(t)) {
                addPicture(el, xf, ctx, out);
            } else if ("p:graphicFrame".equals(t)) {
                addTable(el, xf, ctx, out);
            } else if ("p:grpSp".equals(t)) {
                Element grpPr = childTag(el, "p:grpSpPr");
                Element gx = grpPr == null ? null : firstTag(grpPr, "a:xfrm");
                Xf local = IDENTITY;
                if (gx != null) {
                    Element off = firstTag(gx, "a:off");
                    Element ext = firstTag(gx, "a:ext");
                    Element chOff = firstTag(gx, "a:chOff");
                    Element chExt = firstTag(gx, "a:chExt");
                    if (off != null && ext != null && chOff != null && chExt != null) {
                        double cw = Double.parseDouble(chExt.getAttribute("cx"));
                        double chh = Double.parseDouble(chExt.getAttribute("cy"));
                        double kx = cw > 0 ? Double.parseDouble(ext.getAttribute("cx")) / cw : 1;
                        double ky = chh > 0 ? Double.parseDouble(ext.getAttribute("cy")) / chh : 1;
                        local = new Xf(Double.parseDouble(off.getAttribute("x")) - Double.parseDouble(chOff.getAttribute("x")) * kx,
                                Double.parseDouble(off.getAttribute("y")) - Double.parseDouble(chOff.getAttribute("y")) * ky, kx, ky);
                    }
                }
                collectShapes(el, compose(xf, local), ctx, out);
            }
        }
    }

    /** x, y, width, height in points and rotation in degrees, or null when the shape has no position of its own. */
    private static double[] boxOf(Element el, Xf xf) {
        Element xfrm = firstTag(el, "a:xfrm");
        Element off = xfrm == null ? null : firstTag(xfrm, "a:off");
        Element ext = xfrm == null ? null : firstTag(xfrm, "a:ext");
        if (off == null || ext == null) return null;
        double x = xf.ox + xf.kx * Double.parseDouble(off.getAttribute("x"));
        double y = xf.oy + xf.ky * Double.parseDouble(off.getAttribute("y"));
        double w = xf.kx * Double.parseDouble(ext.getAttribute("cx"));
        double h = xf.ky * Double.parseDouble(ext.getAttribute("cy"));
        double rot = xfrm.hasAttribute("rot") ? Double.parseDouble(xfrm.getAttribute("rot")) / 60000.0 : 0;
        return new double[]{x / 12700.0, y / 12700.0, w / 12700.0, h / 12700.0, rot};
    }

    private static void addShape(Element sp, Xf xf, PptCtx ctx, JSONArray out) throws Exception {
        double[] b = boxOf(sp, xf);
        if (b == null) return;
        JSONObject o = new JSONObject().put("x", b[0]).put("y", b[1]).put("w", b[2]).put("h", b[3]);
        if (b[4] != 0) o.put("rot", b[4]);
        String geom = "rect";
        String fill = null;
        String line = null;
        double lw = 0.75;
        Element spPr = childTag(sp, "p:spPr");
        if (spPr != null) {
            Element pg = firstTag(spPr, "a:prstGeom");
            if (pg != null) geom = pg.getAttribute("prst");
            Element sf = childTag(spPr, "a:solidFill");
            if (sf != null) {
                fill = resolveColor(colorChild(sf), ctx);
            } else {
                Element gf = childTag(spPr, "a:gradFill");
                Element gs = gf == null ? null : firstTag(gf, "a:gs");
                if (gs != null) fill = resolveColor(colorChild(gs), ctx);
            }
            Element ln = childTag(spPr, "a:ln");
            if (ln != null && childTag(ln, "a:noFill") == null) {
                line = resolveColor(colorChild(childTag(ln, "a:solidFill")), ctx);
                if (ln.hasAttribute("w")) lw = Double.parseDouble(ln.getAttribute("w")) / 12700.0;
            }
        }
        o.put("geom", geom);
        if (fill != null) o.put("fill", fill);
        if (line != null) o.put("line", line).put("lw", lw);
        JSONArray paras = new JSONArray();
        Element body = childTag(sp, "p:txBody");
        if (body != null) {
            Element bp = childTag(body, "a:bodyPr");
            o.put("anchor", bp == null ? "" : bp.getAttribute("anchor"));
            // PowerPoint's own shrink-to-fit: scale the text and the line spacing the same way
            Element na = bp == null ? null : childTag(bp, "a:normAutofit");
            o.put("fs", na == null || !na.hasAttribute("fontScale") ? 1.0 : Double.parseDouble(na.getAttribute("fontScale")) / 100000.0);
            o.put("ls", na == null || !na.hasAttribute("lnSpcReduction") ? 1.0 : 1.0 - Double.parseDouble(na.getAttribute("lnSpcReduction")) / 100000.0);
            // Text insets (pt) on each side; PowerPoint's defaults are 7.2 left/right and 3.6 top/bottom
            o.put("pad", insets(bp, 3.6, 7.2, 3.6, 7.2));
            Element ph = firstTag(sp, "p:ph");
            String phType = ph == null ? "" : ph.getAttribute("type");
            double defSize = "title".equals(phType) || "ctrTitle".equals(phType) ? 40 : 20;
            String defText = schemeHex("tx1", ctx);
            for (Element p : childElements(body)) {
                if ("a:p".equals(p.getTagName())) paras.put(paragraph(p, ctx, defSize, defText));
            }
        }
        if (paras.length() > 0) o.put("paras", paras);
        if (fill == null && line == null && paras.length() == 0) return;
        out.put(o);
    }

    private static JSONObject paragraph(Element p, PptCtx ctx, double defSize, String defText) throws Exception {
        Element pPr = childTag(p, "a:pPr");
        String algn = pPr == null ? "" : pPr.getAttribute("algn");
        String align = "ctr".equals(algn) ? "center" : "r".equals(algn) ? "right" : "just".equals(algn) ? "justify" : "left";
        JSONArray runs = new JSONArray();
        Element bu = childTag(pPr, "a:buChar");
        if (bu != null && !bu.getAttribute("char").isEmpty()) {
            runs.put(new JSONObject().put("text", bu.getAttribute("char") + " ").put("size", defSize).put("color", defText));
        }
        double size = defSize;
        for (Element c : childElements(p)) {
            String t = c.getTagName();
            if ("a:br".equals(t)) {
                runs.put(new JSONObject().put("br", true));
                continue;
            }
            if (!"a:r".equals(t) && !"a:fld".equals(t)) continue;
            Element rPr = childTag(c, "a:rPr");
            Element tx = childTag(c, "a:t");
            double sz = defSize;
            boolean bold = false;
            boolean italic = false;
            String color = defText;
            String font = "";
            if (rPr != null) {
                if (rPr.hasAttribute("sz")) sz = Double.parseDouble(rPr.getAttribute("sz")) / 100.0;
                bold = "1".equals(rPr.getAttribute("b"));
                italic = "1".equals(rPr.getAttribute("i"));
                String cc = resolveColor(colorChild(childTag(rPr, "a:solidFill")), ctx);
                if (cc != null) color = cc;
                font = fontName(latinOf(rPr), ctx);
            }
            if (font.isEmpty()) font = ctx.minorFont;
            runs.put(new JSONObject().put("text", tx == null ? "" : tx.getTextContent()).put("size", sz)
                    .put("bold", bold).put("italic", italic).put("color", color).put("font", font));
            size = sz;
        }
        Element pct = childTag(childTag(pPr, "a:lnSpc"), "a:spcPct");
        double lh = pct == null ? 0 : Double.parseDouble(pct.getAttribute("val")) / 100000.0;
        return new JSONObject().put("align", align).put("size", size).put("runs", runs)
                .put("lh", lh).put("before", spacePts(pPr, "a:spcBef")).put("after", spacePts(pPr, "a:spcAft"));
    }

    private static void addPicture(Element pic, Xf xf, PptCtx ctx, JSONArray out) throws Exception {
        double[] b = boxOf(pic, xf);
        Element blip = firstTag(pic, "a:blip");
        if (b == null || blip == null) return;
        String target = ctx.rels.get(blip.getAttribute("r:embed"));
        if (target == null) return;
        String part = resolvePartPath(ctx.slidePath, target);
        byte[] img = ctx.parts.get(part);
        String lower = part.toLowerCase(Locale.ROOT);
        String mime = lower.endsWith(".png") ? "image/png"
                : (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) ? "image/jpeg"
                : lower.endsWith(".gif") ? "image/gif" : null;
        if (img == null || mime == null) return;
        Element src = firstTag(pic, "a:srcRect");
        JSONObject o = new JSONObject().put("x", b[0]).put("y", b[1]).put("w", b[2]).put("h", b[3]).put("geom", "rect")
                .put("pic", "data:" + mime + ";base64," + android.util.Base64.encodeToString(img, android.util.Base64.NO_WRAP))
                .put("cl", frac(src, "l")).put("ct", frac(src, "t")).put("cr", frac(src, "r")).put("cb", frac(src, "b"));
        if (b[4] != 0) o.put("rot", b[4]);
        out.put(o);
    }

    /** Insets (top, right, bottom, left) in points from a bodyPr, using the defaults where not set. */
    private static JSONArray insets(Element bp, double t, double r, double b, double l) throws Exception {
        if (bp != null) {
            if (bp.hasAttribute("tIns")) t = Double.parseDouble(bp.getAttribute("tIns")) / 12700.0;
            if (bp.hasAttribute("rIns")) r = Double.parseDouble(bp.getAttribute("rIns")) / 12700.0;
            if (bp.hasAttribute("bIns")) b = Double.parseDouble(bp.getAttribute("bIns")) / 12700.0;
            if (bp.hasAttribute("lIns")) l = Double.parseDouble(bp.getAttribute("lIns")) / 12700.0;
        }
        return new JSONArray().put(t).put(r).put(b).put(l);
    }

    /** Space before or after a paragraph, in points (spcPts is in hundredths of a point). */
    private static double spacePts(Element pPr, String tag) {
        Element pts = childTag(childTag(pPr, tag), "a:spcPts");
        return pts == null ? 0 : Double.parseDouble(pts.getAttribute("val")) / 100.0;
    }

    /** A table in a slide: each cell is drawn as a box with its fill, border and text. */
    private static void addTable(Element gf, Xf xf, PptCtx ctx, JSONArray out) throws Exception {
        Element xfrm = childTag(gf, "p:xfrm");
        Element tbl = firstTag(gf, "a:tbl");
        if (xfrm == null || tbl == null) return;
        Element off = firstTag(xfrm, "a:off");
        Element ext = firstTag(xfrm, "a:ext");
        if (off == null || ext == null) return;
        double x0 = xf.ox + xf.kx * Double.parseDouble(off.getAttribute("x"));
        double y0 = xf.oy + xf.ky * Double.parseDouble(off.getAttribute("y"));
        List<Double> colW = new ArrayList<>();
        Element grid = firstTag(tbl, "a:tblGrid");
        if (grid != null) {
            for (Element gc : childElements(grid)) colW.add(xf.kx * Double.parseDouble(gc.getAttribute("w")));
        }
        double y = y0;
        for (Element tr : childElements(tbl)) {
            if (!"a:tr".equals(tr.getTagName())) continue;
            double rowH = xf.ky * Double.parseDouble(tr.getAttribute("h"));
            double x = x0;
            int col = 0;
            for (Element tc : childElements(tr)) {
                if (!"a:tc".equals(tc.getTagName())) continue;
                double cw = col < colW.size() ? colW.get(col) : 0;
                col++;
                if ("1".equals(tc.getAttribute("hMerge"))) {
                    x += cw;
                    continue;
                }
                Element tcPr = childTag(tc, "a:tcPr");
                String fill = tcPr == null ? null : resolveColor(colorChild(childTag(tcPr, "a:solidFill")), ctx);
                JSONObject o = new JSONObject().put("x", x / 12700.0).put("y", y / 12700.0)
                        .put("w", cw / 12700.0).put("h", rowH / 12700.0)
                        .put("geom", "rect").put("line", "#bfbfbf").put("lw", 0.5).put("pad", insets(null, 3.6, 3.6, 3.6, 3.6)).put("clip", true)
                        .put("fs", 1.0).put("ls", 1.0);
                if (fill != null) o.put("fill", fill);
                if (tcPr != null && "ctr".equals(tcPr.getAttribute("anchor"))) o.put("anchor", "ctr");
                JSONArray paras = new JSONArray();
                Element body = childTag(tc, "a:txBody");
                if (body != null) {
                    String defText = schemeHex("tx1", ctx);
                    for (Element p : childElements(body)) {
                        if ("a:p".equals(p.getTagName())) paras.put(paragraph(p, ctx, 18, defText));
                    }
                }
                if (paras.length() > 0) o.put("paras", paras);
                out.put(o);
                x += cw;
            }
            y += rowH;
        }
    }

    private static double frac(Element e, String attr) {
        return e != null && e.hasAttribute(attr) ? Double.parseDouble(e.getAttribute(attr)) / 100000.0 : 0;
    }

    private static List<Element> childElements(Element el) {
        List<Element> out = new ArrayList<>();
        org.w3c.dom.NodeList nl = el.getChildNodes();
        for (int i = 0; i < nl.getLength(); i++) {
            org.w3c.dom.Node n = nl.item(i);
            if (n instanceof Element) out.add((Element) n);
        }
        return out;
    }

    private static Element childTag(Element parent, String name) {
        if (parent == null) return null;
        for (Element c : childElements(parent)) {
            if (name.equals(c.getTagName())) return c;
        }
        return null;
    }

    private static Element colorChild(Element fill) {
        if (fill == null) return null;
        for (Element c : childElements(fill)) {
            if ("a:srgbClr".equals(c.getTagName()) || "a:schemeClr".equals(c.getTagName())) return c;
        }
        return null;
    }

    private static Element firstTag(Element el, String tag) {
        NodeList l = el.getElementsByTagName(tag);
        return l.getLength() > 0 ? (Element) l.item(0) : null;
    }

    private static Map<String, String> slideRelTargets(Map<String, byte[]> parts, String slidePath) throws Exception {
        Map<String, String> m = new HashMap<>();
        byte[] x = parts.get("ppt/slides/_rels/" + new File(slidePath).getName() + ".rels");
        if (x == null) return m;
        NodeList rs = parseXml(x).getElementsByTagName("Relationship");
        for (int i = 0; i < rs.getLength(); i++) {
            Element r = (Element) rs.item(i);
            m.put(r.getAttribute("Id"), r.getAttribute("Target"));
        }
        return m;
    }

    private static String resolvePartPath(String slidePath, String target) {
        if (target.startsWith("/")) return target.substring(1);
        if (target.startsWith("../")) return "ppt/" + target.substring(3);
        return "ppt/slides/" + target;
    }

    private static int slideNumber(String part) {
        return Integer.parseInt(part.replaceAll("\\D", ""));
    }

    @JavascriptInterface
    public String pdfToWord(final String path, final String uri, final boolean sameLook) {
        return docStartJob("docx", () -> {
            File dir = docDir(path);
            File src = pdfSource(path, uri);
            String base = baseName(sourceName(path, uri));
            File out = uniqueFile(dir, sameLook ? base : base + " (editable)", ".docx");
            pdfToDocxFile(src, out, sameLook);
            docJobDone("docx", new JSONObject().put("ok", true).put("name", out.getName()));
        });
    }

    @JavascriptInterface
    public String pdfToImages(final String path, final String uri) {
        return docStartJob("images", () -> {
            File parent = docDir(path);
            File src = pdfSource(path, uri);
            String base = baseName(sourceName(path, uri));
            try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(src, ParcelFileDescriptor.MODE_READ_ONLY)) {
                PdfRenderer renderer = new PdfRenderer(pfd);
                try {
                    int count = renderer.getPageCount();
                    File dir = uniqueFile(parent, base + " (" + count + " pages)", "");
                    if (!dir.mkdirs()) throw new IOException("The folder could not be created");
                    for (int i = 0; i < count; i++) {
                        byte[] jpg = renderPageJpeg(renderer, i, 1240);
                        try (FileOutputStream out = new FileOutputStream(
                                new File(dir, String.format(Locale.US, "page-%03d.jpg", i + 1)))) {
                            out.write(jpg);
                        }
                    }
                    docJobDone("images", new JSONObject().put("ok", true).put("name", dir.getName()).put("count", count));
                } finally {
                    renderer.close();
                }
            }
        });
    }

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

    /** True when the app can read every folder (Android 11+ needs "All files" access for documents). */
    @JavascriptInterface
    public boolean hasAllFilesAccess() {
        return Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager();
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
                docCache = null;   // a new scan walks the documents again
                List<Item> all = queryMedia(null);

                allItemsCache = all;
                // Main folders = the folders directly under storage, each with its folder, file and size totals
                JSONArray folders = buildBrowse(rootPath()).getJSONArray("folders");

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

    // ---------- Folder levels ----------

    private volatile List<Item> allItemsCache = new ArrayList<>();
    private volatile String browseJson = "{}";

    private static String rootPath() {
        return Environment.getExternalStorageDirectory().getAbsolutePath();
    }

    /** One folder level: its subfolders (with folder, file and size totals) and the media and documents directly in it. */
    private JSONObject buildBrowse(String dirPath) throws JSONException {
        String dir = dirPath == null || dirPath.isEmpty() ? rootPath() : dirPath;
        if (dir.length() > 1 && dir.endsWith("/")) dir = dir.substring(0, dir.length() - 1);
        String prefix = dir + "/";
        Map<String, long[]> totals = new TreeMap<>();
        Map<String, Set<String>> subs = new HashMap<>();
        List<Item> direct = new ArrayList<>();
        for (Item it : allItemsCache) {
            String p = it.path == null ? "" : it.path;
            if (!p.startsWith(prefix)) continue;
            String[] parts = p.substring(prefix.length()).split("/");
            if (parts.length == 1) {
                if (!it.isDoc) direct.add(it);   // this folder's documents are scanned below
                continue;
            }
            long[] t = totals.get(parts[0]);
            if (t == null) {
                t = new long[2];
                totals.put(parts[0], t);
                subs.put(parts[0], new HashSet<String>());
            }
            t[0]++;
            t[1] += it.size;
            if (parts.length >= 3) subs.get(parts[0]).add(parts[1]);
        }
        File[] childDirs = new File(dir).listFiles();
        if (childDirs != null) {
            for (File c : childDirs) {
                if (!c.isDirectory()) continue;
                String cn = c.getName();
                if (cn.startsWith(".") || cn.equals("Android")) continue;
                long[] t = totals.get(cn);
                if (t == null) {
                    t = new long[2];
                    totals.put(cn, t);
                    subs.put(cn, new HashSet<String>());
                }
                File[] grand = c.listFiles();
                if (grand != null) {
                    for (File g : grand) {
                        if (g.isDirectory() && !g.getName().startsWith(".") && !g.getName().equals("Android")) {
                            subs.get(cn).add(g.getName());
                        } else if (g.isFile() && isDocName(g.getName())) {
                            t[0]++;          // documents directly in this subfolder
                            t[1] += g.length();
                        }
                    }
                }
            }
        }
        JSONArray folders = new JSONArray();
        for (Map.Entry<String, long[]> e : totals.entrySet()) {
            long[] t = e.getValue();
            JSONObject f = new JSONObject();
            f.put("id", prefix + e.getKey());
            f.put("name", e.getKey());
            f.put("folderCount", subs.get(e.getKey()).size());
            f.put("fileCount", t[0]);
            f.put("count", t[0]);
            f.put("sizeBytes", t[1]);
            f.put("sizeFormatted", formatSize(t[1]));
            folders.put(f);
        }
        direct.addAll(docsFor(dir));
        JSONArray files = new JSONArray();
        for (Item it : direct) files.put(toJson(it));
        return new JSONObject().put("path", dir).put("folders", folders).put("files", files);
    }

    /** Loads one folder level in the background. An empty path means the storage root (main folders). */
    @JavascriptInterface
    public void browseFolderAsync(final String dirPath) {
        lastBrowsePath = dirPath == null ? "" : dirPath;
        new Thread(() -> {
            try {
                browseJson = buildBrowse(dirPath).toString();
            } catch (Exception e) {
                e.printStackTrace();
                browseJson = "{}";
            }
            activity.evaluate("window.onDirectBrowseLoaded && window.onDirectBrowseLoaded()");
        }).start();
    }

    @JavascriptInterface
    public String getCachedBrowseJson() {
        return browseJson;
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
        refreshFilesAsync(lastBrowsePath);
        if (lastFolderId != null) loadFolderItemsAsync(lastFolderId);
    }

    /** Rescans storage and reloads the folder the person is in. Used after files are created or deleted. */
    @JavascriptInterface
    public void refreshFilesAsync(final String dirPath) {
        new Thread(() -> {
            try {
                docCache = null;
                allItemsCache = queryMedia(null);
                String here = dirPath == null || dirPath.isEmpty() ? rootPath() : dirPath;
                browseJson = buildBrowse(here).toString();
                JSONArray folders = buildBrowse(rootPath()).getJSONArray("folders");
                JSONArray recent = new JSONArray();
                int limit = Math.min(allItemsCache.size(), 300);
                for (int i = 0; i < limit; i++) recent.put(toJson(allItemsCache.get(i)));
                JSONObject out = new JSONObject();
                out.put("folders", folders);
                out.put("recent", recent);
                foldersJson = out.toString();
            } catch (Exception e) {
                e.printStackTrace();
            }
            activity.evaluate("window.onFilesRefreshed && window.onFilesRefreshed()");
        }).start();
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
     * Takes a JSON array of {"uri": "...", "path": "..."} and returns a JSON array of booleans.
     * With All files access the file is deleted directly by its path (no prompt needed).
     * Only items that cannot be deleted that way go to ONE system delete prompt; their
     * results arrive afterwards via refreshAfterDelete().
     */
    @JavascriptInterface
    public String deleteMediaBatch(String json) {
        JSONArray results = new JSONArray();
        List<Uri> needPrompt = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String uri = o.optString("uri", "");
                String path = o.optString("path", "");
                boolean ok = deleteDirect(path, uri);
                results.put(ok);
                if (!ok && uri.startsWith("content://")) needPrompt.add(Uri.parse(uri));
            }
        } catch (JSONException e) {
            return "[]";
        }
        if (!needPrompt.isEmpty()) requestBatchDelete(needPrompt);
        return results.toString();
    }

    /** Deletes one file by its path (All files access), then removes its MediaStore row. */
    private boolean deleteDirect(String path, String uri) {
        if (path == null || path.isEmpty() || !hasAllFilesAccess()) return false;
        File f = new File(path);
        if (!f.exists() || !f.delete()) return false;
        try {
            if (uri != null && uri.startsWith("content://")) {
                activity.getContentResolver().delete(Uri.parse(uri), null, null);
            }
        } catch (Exception ignored) {
        }
        MediaScannerConnection.scanFile(activity, new String[]{path}, null, null);
        return true;
    }

    /** Deletes whole folders (with everything in them) by path. Needs All files access. Returns how many were removed. */
    @JavascriptInterface
    public int deleteFolders(String json) {
        int done = 0;
        if (!hasAllFilesAccess()) return 0;
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                File d = new File(arr.getString(i));
                if (!d.isDirectory()) continue;
                deleteTree(d);
                try {
                    // Remove the MediaStore rows of everything that was under this folder
                    activity.getContentResolver().delete(MediaStore.Files.getContentUri("external"),
                            MediaStore.Files.FileColumns.DATA + " LIKE ?", new String[]{d.getAbsolutePath() + "/%"});
                } catch (Exception ignored) {
                }
                if (!d.exists()) done++;
            }
        } catch (JSONException e) {
            e.printStackTrace();
        }
        return done;
    }

    private static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) {
            for (File k : kids) deleteTree(k);
        }
        f.delete();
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

    /** An address other apps can read. Files found on disk are looked up in MediaStore (file:// is refused by other apps). */
    private Uri shareableUri(String uri, String path) {
        Uri u = Uri.parse(uri);
        if (!"file".equals(u.getScheme())) return u;
        String p = path != null && !path.isEmpty() ? path : u.getPath();
        Uri files = MediaStore.Files.getContentUri("external");
        try (Cursor c = activity.getContentResolver().query(files, new String[]{MediaStore.MediaColumns._ID},
                MediaStore.MediaColumns.DATA + "=?", new String[]{p}, null)) {
            if (c != null && c.moveToFirst()) return ContentUris.withAppendedId(files, c.getLong(0));
        } catch (Exception ignored) {
        }
        return u;
    }

    @JavascriptInterface
    public void shareMedia(final String uri, String path, final String mime) {
        activity.runOnUiThread(() -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType(mime == null || mime.isEmpty() ? "*/*" : mime);
            send.putExtra(Intent.EXTRA_STREAM, shareableUri(uri, path));
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(send, "Share media"));
        });
    }

    /** Opens the file with another app of the user's choice (Word, PDF reader, etc.). */
    @JavascriptInterface
    public void openWithExternal(final String uri, String path, final String mime) {
        activity.runOnUiThread(() -> {
            Intent v = new Intent(Intent.ACTION_VIEW);
            v.setDataAndType(shareableUri(uri, path), mime == null || mime.isEmpty() ? "*/*" : mime);
            v.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            activity.startActivity(Intent.createChooser(v, "Open with"));
        });
    }

    /** ZIP: the entries inside a ZIP file, for the list in the viewer. */
    @JavascriptInterface
    public String zipList(String path, String uri) {
        try {
            return docOk(ArchiveOps.list(ArchiveOps.workFile(activity, path, uri, "list.zip")));
        } catch (Exception e) {
            return docErr(e);
        }
    }

    @JavascriptInterface
    public String zipDestinations(String path) {
        try {
            File here = path == null || path.isEmpty() ? null : new File(path).getParentFile();
            return docOk(ArchiveOps.destinations(here));
        } catch (Exception e) {
            return docErr(e);
        }
    }

    @JavascriptInterface
    public String zipExtract(String path, String uri, String destPath) {
        try {
            File zip = ArchiveOps.workFile(activity, path, uri, "extract.zip");
            File dest = destPath == null || destPath.isEmpty()
                    ? new File(Environment.getExternalStorageDirectory(), "Download") : new File(destPath);
            return docOk(ArchiveOps.extract(activity, zip, dest));
        } catch (Exception e) {
            return docErr(e);
        }
    }

    @JavascriptInterface
    public String zipSelection(String itemsJson, String outDir, String name) {
        try {
            File out = outDir == null || outDir.isEmpty()
                    ? new File(Environment.getExternalStorageDirectory(), "Download") : new File(outDir);
            return docOk(ArchiveOps.zipSelection(activity, new JSONArray(itemsJson), out, name));
        } catch (Exception e) {
            return docErr(e);
        }
    }

    /** Opens an HTML file full screen in its own window. */
    @JavascriptInterface
    public void openHtmlPage(final String path, final String uri) {
        activity.runOnUiThread(() -> {
            Intent i = new Intent(activity, HtmlPageActivity.class);
            i.putExtra("path", path == null ? "" : path);
            i.putExtra("uri", uri == null ? "" : uri);
            activity.startActivity(i);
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
        out.addAll(docsFor(bucketId));
        Collections.sort(out, (a, b) -> Long.compare(b.dateAdded, a.dateAdded));
        return out;
    }

    private static final String[] DOC_EXTS = {".pdf", ".docx", ".xlsx", ".csv", ".txt", ".doc", ".xls", ".pptx", ".ppt", ".html", ".htm", ".zip"};

    /** Documents: PDF, Word, Excel, CSV and text. Found by walking the folders, so folders with only documents show too. */
    /** Documents found by the last full scan; folder opens reuse it instead of walking the storage again. */
    private volatile List<Item> docCache;

    /** Documents directly inside one folder (path). Scanned only when that folder is opened or browsed. */
    private List<Item> docsFor(String bucketId) {
        List<Item> out = new ArrayList<>();
        if (bucketId == null || !bucketId.startsWith("/")) return out;
        File[] kids = new File(bucketId).listFiles();
        if (kids == null) return out;
        String key = String.valueOf(bucketId.toLowerCase(Locale.ROOT).hashCode());
        for (File f : kids) {
            if (!f.isFile() || isMediaName(f.getName())) continue;   // media comes from MediaStore
            boolean doc = isDocName(f.getName());
            Item it = new Item();
            it.id = String.valueOf(f.getAbsolutePath().hashCode());
            it.name = f.getName();
            it.path = f.getAbsolutePath();
            it.size = f.length();
            it.bucketId = key;
            it.bucketName = dirName(bucketId);
            it.dateAdded = f.lastModified() / 1000L;
            it.isDoc = doc;
            it.isOther = !doc;
            if (!doc) {
                String dot = f.getName().contains(".") ? f.getName().substring(f.getName().lastIndexOf('.') + 1).toLowerCase(Locale.ROOT) : "";
                String m = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(dot);
                it.mime = m == null ? "application/octet-stream" : m;
            }
            it.uri = Uri.fromFile(f).toString();
            out.add(it);
        }
        return out;
    }

    private List<Item> scanDocsOnDisk(String bucketId) {
        List<Item> out = new ArrayList<>();
        try {
            scanDocDir(Environment.getExternalStorageDirectory(), 0, out, bucketId);
        } catch (Exception e) {
            e.printStackTrace();
        }
        return out;
    }

    private static final int DOC_MAX_DEPTH = 10;

    private void scanDocDir(File dir, int depth, List<Item> out, String bucketId) {
        File[] kids = dir.listFiles();
        if (kids == null || depth > DOC_MAX_DEPTH) return;
        for (File f : kids) {
            if (f.isDirectory()) {
                String n = f.getName();
                if (n.startsWith(".") || n.equals("Android")) continue;
                scanDocDir(f, depth + 1, out, bucketId);
            } else if (f.isFile() && isDocName(f.getName())) {
                String dirPath = dir.getAbsolutePath();
                // Same folder key MediaStore uses for photos and videos (hash of the lower-case folder path)
                String key = String.valueOf(dirPath.toLowerCase(Locale.ROOT).hashCode());
                if (bucketId != null && !bucketId.equals(key)) continue;
                Item it = new Item();
                it.id = String.valueOf(f.getAbsolutePath().hashCode());
                it.name = f.getName();
                it.path = f.getAbsolutePath();
                it.size = f.length();
                it.bucketId = key;
                it.bucketName = dirName(dirPath);
                it.dateAdded = f.lastModified() / 1000L;
                it.isDoc = true;
                it.uri = Uri.fromFile(f).toString();
                out.add(it);
            }
        }
    }

    private static final String[] MEDIA_EXTS = {".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp", ".heic", ".heif",
            ".mp4", ".mkv", ".mov", ".avi", ".webm", ".3gp", ".m4v", ".mp3", ".m4a", ".aac", ".wav", ".ogg", ".flac", ".opus", ".amr"};

    private static boolean isMediaName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        for (String e : MEDIA_EXTS) {
            if (n.endsWith(e)) return true;
        }
        return false;
    }

    private static boolean isDocName(String name) {
        String n = name.toLowerCase(Locale.ROOT);
        for (String e : DOC_EXTS) {
            if (n.endsWith(e)) return true;
        }
        return false;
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
        o.put("isDoc", it.isDoc);
        o.put("isOther", it.isOther);
        o.put("mime", it.mime == null ? ((it.isDoc || it.isOther) ? "application/octet-stream" : it.isAudio ? "audio/mpeg" : it.isVideo ? "video/mp4" : "image/jpeg") : it.mime);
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
