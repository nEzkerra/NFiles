package com.nfiles.app;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.nfiles.app.FileModels.ProgressInfo;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Native GitHub Releases auto-updater: silent background check with 6h cache,
 * live manual check, Quick-Peek-style release modal, DotMatrix APK download progress,
 * and standard Android package installer hand-off.
 */
final class UpdateController {

    static final String CURRENT_VERSION = "0.8.1";
    private static final String LATEST_RELEASE_API = "https://api.github.com/repos/nEzkerra/NFiles/releases/latest";
    private static final long AUTO_CHECK_INTERVAL_MS = 6L * 60L * 60L * 1000L;
    private static final int CONNECT_TIMEOUT_MS = 8000;
    private static final int READ_TIMEOUT_MS = 8000;
    private static final int MAX_REDIRECTS = 5;

    interface Host {
        void onUpdateStateChanged(boolean newlyDiscovered);
        void showModalContent();
        void closeModal();
        void showToast(String msg);
        AtomicBoolean beginImmediateProgressOp();
        FileRepository.OperationListener getOperationListener();
    }

    static final class ReleaseInfo {
        final String tagName;
        final String version;
        final String notes;
        final String apkUrl;
        final String apkName;
        final long apkSize;

        ReleaseInfo(String tagName, String version, String notes,
                    String apkUrl, String apkName, long apkSize) {
            this.tagName = tagName;
            this.version = version;
            this.notes = notes;
            this.apkUrl = apkUrl;
            this.apkName = apkName;
            this.apkSize = apkSize;
        }
    }

    private static final class FetchResult {
        final ReleaseInfo release;
        final boolean error;

        FetchResult(ReleaseInfo release, boolean error) {
            this.release = release;
            this.error = error;
        }
    }

    private final Context ctx;
    private final ThemePalette theme;
    private final AppStrings strings;
    private final ThemePalette.Prefs prefs;
    private final Handler mainHandler;
    private final Host host;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "nfiles-updater");
        t.setDaemon(true);
        return t;
    });

    private ReleaseInfo availableRelease;
    private boolean checking = false;
    private boolean lastCheckUpToDate = false;
    private File pendingInstallApk = null;

    UpdateController(Context ctx, ThemePalette theme, AppStrings strings,
                     ThemePalette.Prefs prefs, Handler mainHandler, Host host) {
        this.ctx = ctx;
        this.theme = theme;
        this.strings = strings;
        this.prefs = prefs;
        this.mainHandler = mainHandler;
        this.host = host;
    }

    boolean hasAvailableUpdate() {
        return availableRelease != null;
    }

    boolean isChecking() {
        return checking;
    }

    boolean isLastCheckUpToDate() {
        return lastCheckUpToDate;
    }

    String getAvailableTag() {
        return availableRelease != null ? availableRelease.tagName : "";
    }

    void checkOnStartupSilent() {
        executor.execute(() -> {
            cleanupUpdateCache();

            ReleaseInfo cached = loadCachedRelease();
            if (cached != null) {
                if (isVersionNewer(cached.version, CURRENT_VERSION)) {
                    mainHandler.post(() -> {
                        availableRelease = cached;
                        lastCheckUpToDate = false;
                        host.onUpdateStateChanged(false);
                    });
                } else {
                    prefs.clearCachedUpdate();
                }
            }

            long now = System.currentTimeMillis();
            long last = prefs.getLastUpdateCheckMs();
            if (last != 0L && now >= last && (now - last) < AUTO_CHECK_INTERVAL_MS) {
                return;
            }

            FetchResult res = fetchLatestRelease();
            if (res.error) return;

            prefs.setLastUpdateCheckMs(System.currentTimeMillis());
            if (res.release != null && isVersionNewer(res.release.version, CURRENT_VERSION)) {
                saveCachedRelease(res.release);
                final ReleaseInfo found = res.release;
                mainHandler.post(() -> {
                    boolean wasNull = (availableRelease == null);
                    availableRelease = found;
                    lastCheckUpToDate = false;
                    host.onUpdateStateChanged(wasNull);
                });
            } else {
                prefs.clearCachedUpdate();
                mainHandler.post(() -> {
                    availableRelease = null;
                    host.onUpdateStateChanged(false);
                });
            }
        });
    }

    void checkManually(LinearLayout modalCard) {
        if (checking) return;
        checking = true;
        lastCheckUpToDate = false;
        host.onUpdateStateChanged(false);

        executor.execute(() -> {
            FetchResult res = fetchLatestRelease();
            mainHandler.post(() -> {
                checking = false;
                if (res.error) {
                    host.onUpdateStateChanged(false);
                    host.showToast(strings.get("update_check_error"));
                    return;
                }
                prefs.setLastUpdateCheckMs(System.currentTimeMillis());
                if (res.release != null && isVersionNewer(res.release.version, CURRENT_VERSION)) {
                    saveCachedRelease(res.release);
                    availableRelease = res.release;
                    lastCheckUpToDate = false;
                    host.onUpdateStateChanged(false);
                    showUpdateAvailableModal(modalCard, res.release);
                } else {
                    prefs.clearCachedUpdate();
                    availableRelease = null;
                    lastCheckUpToDate = true;
                    host.onUpdateStateChanged(false);
                    host.showToast(strings.get("update_none_available"));
                }
            });
        });
    }

    void onResume() {
        if (pendingInstallApk != null && pendingInstallApk.exists()) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O
                    || ctx.getPackageManager().canRequestPackageInstalls()) {
                File apk = pendingInstallApk;
                pendingInstallApk = null;
                launchApkInstaller(apk);
            }
        }
    }

    void shutdown() {
        executor.shutdownNow();
    }

    private ReleaseInfo loadCachedRelease() {
        String tag = prefs.getCachedUpdateTag();
        String ver = prefs.getCachedUpdateVersion();
        String url = prefs.getCachedUpdateApkUrl();
        String name = prefs.getCachedUpdateApkName();
        if (tag.isEmpty() || ver.isEmpty() || url.isEmpty() || name.isEmpty()) {
            return null;
        }
        return new ReleaseInfo(tag, ver, prefs.getCachedUpdateNotes(), url, name, prefs.getCachedUpdateApkSize());
    }

    private void saveCachedRelease(ReleaseInfo info) {
        prefs.saveCachedUpdate(info.tagName, info.version, info.notes, info.apkUrl, info.apkName, info.apkSize);
    }

    private void cleanupUpdateCache() {
        try {
            File dir = new File(ctx.getCacheDir(), "updates");
            if (!dir.exists()) return;
            File[] children = dir.listFiles();
            if (children == null) return;
            String currentVersionFile = "NFiles-v" + CURRENT_VERSION + "-native.apk";
            for (File f : children) {
                if (f.getName().endsWith(".part") || currentVersionFile.equals(f.getName())) {
                    // Clean partial downloads or installer APKs already applied
                    f.delete();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private FetchResult fetchLatestRelease() {
        HttpURLConnection conn = null;
        try {
            URL url = URI.create(LATEST_RELEASE_API).toURL();
            conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "NFiles/" + CURRENT_VERSION);

            int code = conn.getResponseCode();
            if (code == 404) {
                return new FetchResult(null, false);
            }
            if (code < 200 || code >= 300) {
                return new FetchResult(null, true);
            }

            String jsonText;
            try (InputStream in = new BufferedInputStream(conn.getInputStream())) {
                jsonText = readAllUtf8(in);
            }
            JSONObject obj = new JSONObject(jsonText);
            if (obj.optBoolean("draft", false) || obj.optBoolean("prerelease", false)) {
                return new FetchResult(null, false);
            }

            String tag = obj.optString("tag_name", "").trim();
            String cleanVersion = normalizeVersion(tag);
            if (cleanVersion.isEmpty()) {
                return new FetchResult(null, false);
            }

            JSONArray assets = obj.optJSONArray("assets");
            String apkUrl = "";
            String apkName = "";
            long apkSize = 0L;
            if (assets != null) {
                for (int i = 0; i < assets.length(); i++) {
                    JSONObject asset = assets.optJSONObject(i);
                    if (asset == null) continue;
                    String name = asset.optString("name", "");
                    String dlUrl = asset.optString("browser_download_url", "");
                    if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".apk")
                            && dlUrl.startsWith("https://")) {
                        apkUrl = dlUrl;
                        apkName = name;
                        apkSize = asset.optLong("size", 0L);
                        break;
                    }
                }
            }
            if (apkUrl.isEmpty()) {
                return new FetchResult(null, false);
            }

            String displayTag = tag.startsWith("v") ? tag : ("v" + cleanVersion);
            String notes = cleanReleaseNotes(obj.optString("body", ""));
            return new FetchResult(new ReleaseInfo(displayTag, cleanVersion, notes, apkUrl, apkName, apkSize), false);
        } catch (Throwable e) {
            return new FetchResult(null, true);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private void showUpdateAvailableModal(LinearLayout modalCard, ReleaseInfo info) {
        modalCard.removeAllViews();

        modalCard.addView(UiKit.createEyebrowHeader(
                ctx, theme, strings.get("update_available_tag"), "NFiles " + info.tagName, 34, host::closeModal));

        LinearLayout pillsRow = new LinearLayout(ctx);
        pillsRow.setOrientation(LinearLayout.HORIZONTAL);
        pillsRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams prLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        prLp.topMargin = dp(12);
        modalCard.addView(pillsRow, prLp);

        addMetaPill(pillsRow, "v" + CURRENT_VERSION + " → " + info.tagName, true);
        if (info.apkSize > 0L) {
            addMetaPill(pillsRow, FileModels.formatSize(info.apkSize), false);
        }
        addMetaPill(pillsRow, "APK v3", false);

        LinearLayout notesBox = new LinearLayout(ctx);
        notesBox.setOrientation(LinearLayout.VERTICAL);
        notesBox.setPadding(dp(14), dp(12), dp(14), dp(12));
        notesBox.setBackground(ThemePalette.rounded(theme.surface2, dp(20), 0, 0));

        TextView notesHdr = new TextView(ctx);
        notesHdr.setText(strings.get("update_whats_new"));
        notesHdr.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        notesHdr.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        notesHdr.setTextColor(theme.muted);
        LinearLayout.LayoutParams nhLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nhLp.bottomMargin = dp(6);
        notesBox.addView(notesHdr, nhLp);

        UiKit.MaxHeightScrollView notesScroll = new UiKit.MaxHeightScrollView(ctx, dp(190));
        notesScroll.setVerticalScrollBarEnabled(false);

        TextView notesTv = new TextView(ctx);
        String bodyText = (info.notes != null && !info.notes.isEmpty())
                ? info.notes
                : strings.get("update_default_notes");
        notesTv.setText(bodyText);
        notesTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        notesTv.setLineSpacing(dp(2.5f), 1.0f);
        notesTv.setTextColor(theme.text);
        notesScroll.addView(notesTv, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        notesBox.addView(notesScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout.LayoutParams nbLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nbLp.topMargin = dp(12);
        nbLp.bottomMargin = dp(14);
        modalCard.addView(notesBox, nbLp);

        LinearLayout actionsRow = new LinearLayout(ctx);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);

        TextView cancelBtn = new TextView(ctx);
        cancelBtn.setText(strings.get("cancel"));
        cancelBtn.setGravity(Gravity.CENTER);
        cancelBtn.setTypeface(Typeface.DEFAULT_BOLD);
        cancelBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        cancelBtn.setTextColor(theme.text);
        cancelBtn.setPadding(dp(14), dp(13), dp(14), dp(13));
        cancelBtn.setBackground(ThemePalette.rippleMask(ThemePalette.rounded(theme.surface2, dp(99), 0, 0), theme.ripple, dp(99)));
        cancelBtn.setOnClickListener(v -> host.closeModal());
        LinearLayout.LayoutParams cLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        cLp.rightMargin = dp(5);
        actionsRow.addView(cancelBtn, cLp);

        TextView updateBtn = new TextView(ctx);
        updateBtn.setText(strings.get("update_btn_update"));
        updateBtn.setGravity(Gravity.CENTER);
        updateBtn.setTypeface(Typeface.DEFAULT_BOLD);
        updateBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
        updateBtn.setTextColor(theme.accentOn);
        updateBtn.setPadding(dp(14), dp(13), dp(14), dp(13));
        updateBtn.setBackground(ThemePalette.rippleMask(ThemePalette.rounded(theme.accent, dp(99), 0, 0), theme.ripple, dp(99)));
        updateBtn.setOnClickListener(v -> startApkDownload(info));
        LinearLayout.LayoutParams uLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        uLp.leftMargin = dp(5);
        actionsRow.addView(updateBtn, uLp);

        modalCard.addView(actionsRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        host.showModalContent();
    }

    private void addMetaPill(LinearLayout row, String label, boolean accentTint) {
        TextView tv = new TextView(ctx);
        tv.setText(label);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        tv.setTypeface(Typeface.MONOSPACE, accentTint ? Typeface.BOLD : Typeface.NORMAL);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        tv.setTextColor(accentTint ? theme.accentText : theme.text);
        tv.setPadding(dp(10), dp(5), dp(10), dp(5));
        tv.setBackground(ThemePalette.rounded(theme.surface2, dp(99), 0, 0));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        row.addView(tv, lp);
    }

    private void startApkDownload(ReleaseInfo info) {
        host.closeModal();
        final AtomicBoolean cancelFlag = host.beginImmediateProgressOp();
        final FileRepository.OperationListener listener = host.getOperationListener();

        final String safeName = sanitizeApkFileName(info.apkName, info.tagName);
        final String opTag = strings.get("update_downloading_tag");
        final String destLabel = "GitHub Releases · " + info.tagName;

        mainHandler.post(() -> listener.onProgress(new ProgressInfo(
                opTag, safeName, destLabel, 0, 0L, Math.max(0L, info.apkSize), 0L, -1L, true)));

        executor.execute(() -> {
            File updatesDir = new File(ctx.getCacheDir(), "updates");
            if (!updatesDir.exists()) updatesDir.mkdirs();
            File partFile = new File(updatesDir, safeName + ".part");
            File finalFile = new File(updatesDir, safeName);
            if (partFile.exists()) partFile.delete();
            if (finalFile.exists()) finalFile.delete();

            HttpURLConnection conn = null;
            try {
                conn = openDownloadConnection(info.apkUrl);
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    throw new IOException("HTTP " + code);
                }

                long headerLen = conn.getContentLengthLong();
                long totalBytes = headerLen > 0L ? headerLen : Math.max(0L, info.apkSize);
                long startMs = System.currentTimeMillis();
                long lastUiMs = 0L;
                long processed = 0L;

                try (InputStream in = new BufferedInputStream(conn.getInputStream());
                     BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(partFile), 16384)) {
                    byte[] buf = new byte[16384];
                    int read;
                    while ((read = in.read(buf)) != -1) {
                        if (cancelFlag.get()) {
                            partFile.delete();
                            mainHandler.post(() -> listener.onDone(strings.get("action_cancelled"), false));
                            return;
                        }
                        out.write(buf, 0, read);
                        processed += read;

                        long now = System.currentTimeMillis();
                        if (now - lastUiMs >= 70L || (totalBytes > 0L && processed >= totalBytes)) {
                            lastUiMs = now;
                            long elapsedMs = Math.max(1L, now - startMs);
                            long speed = (processed * 1000L) / elapsedMs;
                            int pct = totalBytes > 0L ? (int) Math.min(100L, (processed * 100L) / totalBytes) : 0;
                            long eta = (totalBytes > 0L && speed > 0L)
                                    ? Math.max(0L, (totalBytes - processed) / speed)
                                    : -1L;
                            final ProgressInfo pi = new ProgressInfo(
                                    opTag, safeName, destLabel, pct, processed, totalBytes,
                                    speed, eta, totalBytes <= 0L);
                            mainHandler.post(() -> listener.onProgress(pi));
                        }
                    }
                    out.flush();
                }

                if (cancelFlag.get()) {
                    partFile.delete();
                    mainHandler.post(() -> listener.onDone(strings.get("action_cancelled"), false));
                    return;
                }

                if (!partFile.renameTo(finalFile)) {
                    throw new IOException("Failed to finalize downloaded APK");
                }

                final long doneBytes = finalFile.length();
                final long elapsedMs = Math.max(1L, System.currentTimeMillis() - startMs);
                final long finalSpeed = (doneBytes * 1000L) / elapsedMs;
                mainHandler.post(() -> {
                    listener.onProgress(new ProgressInfo(
                            opTag, safeName, destLabel, 100, doneBytes, doneBytes, finalSpeed, 0L, false));
                    listener.onDone(null, false);
                    mainHandler.postDelayed(() -> launchApkInstaller(finalFile), 180L);
                });
            } catch (Throwable e) {
                if (partFile.exists()) partFile.delete();
                if (finalFile.exists()) finalFile.delete();
                mainHandler.post(() -> listener.onDone(strings.get("update_download_error"), false));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    private HttpURLConnection openDownloadConnection(String rawUrl) throws IOException {
        String currentUrl = rawUrl;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            if (!currentUrl.startsWith("https://")) {
                throw new IOException("Blocked non-HTTPS URL");
            }
            URL url = URI.create(currentUrl).toURL();
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);
            conn.setRequestProperty("User-Agent", "NFiles/" + CURRENT_VERSION);
            conn.setRequestProperty("Accept", "application/octet-stream");

            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_MOVED_PERM
                    || code == HttpURLConnection.HTTP_MOVED_TEMP
                    || code == HttpURLConnection.HTTP_SEE_OTHER
                    || code == 307
                    || code == 308) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.isEmpty()) {
                    throw new IOException("Empty redirect location");
                }
                currentUrl = URI.create(currentUrl).resolve(location).toString();
                continue;
            }
            return conn;
        }
        throw new IOException("Too many redirects");
    }

    private void launchApkInstaller(File apkFile) {
        if (apkFile == null || !apkFile.exists()) return;
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    && !ctx.getPackageManager().canRequestPackageInstalls()) {
                pendingInstallApk = apkFile;
                host.showToast(strings.get("update_allow_install_hint"));
                Intent permIntent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES);
                permIntent.setData(Uri.parse("package:" + ctx.getPackageName()));
                permIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(permIntent);
                return;
            }

            Uri uri = NFilesProvider.uriForFile(apkFile);
            Intent installIntent = new Intent(Intent.ACTION_VIEW);
            installIntent.setDataAndType(uri, "application/vnd.android.package-archive");
            installIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(installIntent);
        } catch (Throwable e) {
            host.showToast(strings.get("update_download_error"));
        }
    }

    private static String sanitizeApkFileName(String rawName, String tagName) {
        if (rawName != null && !rawName.isEmpty()) {
            String base = new File(rawName).getName();
            if (base.toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) {
                return base;
            }
        }
        String cleanTag = (tagName == null || tagName.isEmpty()) ? "latest" : tagName.replaceAll("[^A-Za-z0-9._-]", "_");
        return "NFiles-" + cleanTag + ".apk";
    }

    private static String readAllUtf8(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            bos.write(buf, 0, n);
        }
        return bos.toString(StandardCharsets.UTF_8.name());
    }

    private static String cleanReleaseNotes(String raw) {
        if (raw == null) return "";
        String[] lines = raw.replace("\r\n", "\n").replace('\r', '\n').split("\n");
        StringBuilder out = new StringBuilder();
        for (String line : lines) {
            String s = line.trim();
            if (s.isEmpty() || s.equals("---")) continue;
            while (s.startsWith("#")) s = s.substring(1).trim();
            if (s.startsWith("- ") || s.startsWith("* ")) {
                s = "• " + s.substring(2).trim();
            }
            s = s.replace("**", "").replace("`", "");
            if (s.isEmpty()) continue;
            if (out.length() > 0) out.append('\n');
            out.append(s);
        }
        return out.toString();
    }

    private static String normalizeVersion(String tag) {
        if (tag == null) return "";
        String s = tag.trim();
        if (s.startsWith("v") || s.startsWith("V")) {
            s = s.substring(1);
        }
        int dash = s.indexOf('-');
        if (dash >= 0) s = s.substring(0, dash);
        int plus = s.indexOf('+');
        if (plus >= 0) s = s.substring(0, plus);
        return s.trim();
    }

    static boolean isVersionNewer(String remote, String current) {
        String rNorm = normalizeVersion(remote);
        String cNorm = normalizeVersion(current);
        if (rNorm.isEmpty() || cNorm.isEmpty()) return false;
        String[] rParts = rNorm.split("\\.");
        String[] cParts = cNorm.split("\\.");
        int len = Math.max(rParts.length, cParts.length);
        for (int i = 0; i < len; i++) {
            int rVal = i < rParts.length ? parseIntSafe(rParts[i]) : 0;
            int cVal = i < cParts.length ? parseIntSafe(cParts[i]) : 0;
            if (rVal > cVal) return true;
            if (rVal < cVal) return false;
        }
        return false;
    }

    private static int parseIntSafe(String part) {
        if (part == null || part.isEmpty()) return 0;
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < part.length(); i++) {
            char ch = part.charAt(i);
            if (ch >= '0' && ch <= '9') digits.append(ch);
            else break;
        }
        if (digits.length() == 0) return 0;
        try {
            return Integer.parseInt(digits.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private int dp(float v) {
        return ThemePalette.dp(ctx, v);
    }
}
