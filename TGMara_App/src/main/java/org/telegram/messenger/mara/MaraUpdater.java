package org.telegram.messenger.mara;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.SystemClock;
import android.widget.Toast;
import androidx.core.content.FileProvider;
import dev.enodia.tgmara.BuildConfig;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.ActionBar.AlertDialog;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.SocketTimeoutException;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public final class MaraUpdater {
    private static final long MAX_APK = 512L * 1024 * 1024;
    private static final long CHECK_INTERVAL = 15_000;
    private static final AtomicReference<Attempt> active = new AtomicReference<>();
    private static volatile Attempt completed;
    private static volatile File ready;
    private static volatile long readyVersion;
    private static volatile boolean pendingInstall;
    private static long lastAutomaticCheck, lastAutomaticError;
    private static AlertDialog progressDialog, offerDialog;
    private static Activity progressOwner, offerOwner;
    private static Attempt progressAttempt;
    private static long offeredVersion;

    private enum Phase { CHECK, DOWNLOAD, VERIFY }
    private static final class Attempt {
        volatile boolean manual, hidden, updateAvailable;
        volatile String status = text("Проверяю новую версию…", "Checking for a new version…");
        volatile int percent;
        volatile Phase phase = Phase.CHECK;
        final AtomicBoolean uiQueued = new AtomicBoolean();
        File apk;
        long version;
        String error;
        boolean latest;
        Attempt(boolean manual) { this.manual = manual; }
    }
    private static final class InvalidUpdate extends Exception {}

    public static void check(boolean force) {
        Context context = ApplicationLoader.applicationContext;
        if (context == null) return;
        if (pendingInstall && ready != null && ready.isFile()) {
            File pending = ready;
            long version = readyVersion;
            pendingInstall = false;
            AndroidUtilities.runOnUIThread(() -> resumeInstallation(pending, version));
            return;
        }
        Attempt existing = active.get();
        if (existing != null) {
            if (force) { existing.manual = true; existing.hidden = false; }
            AndroidUtilities.runOnUIThread(() -> showProgress(existing));
            return;
        }
        if (BuildConfig.MARA_UPDATES_URL.isEmpty()) {
            if (force) AndroidUtilities.runOnUIThread(() -> showResult(
                    text("Адрес обновлений не настроен", "The update address is not configured"), false));
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (!force && lastAutomaticCheck != 0 && now - lastAutomaticCheck >= 0
                && now - lastAutomaticCheck < CHECK_INTERVAL) return;
        Attempt attempt = new Attempt(force);
        if (!active.compareAndSet(null, attempt)) { check(force); return; }
        lastAutomaticCheck = now;
        AndroidUtilities.runOnUIThread(() -> showProgress(attempt));
        new Thread(() -> run(context, attempt), "mara-updates").start();
    }

    private static void run(Context context, Attempt attempt) {
        File partial = null;
        try {
            URI endpoint = URI.create(BuildConfig.MARA_UPDATES_URL);
            JSONObject manifest = new JSONObject(new String(read(endpoint, 65536), java.nio.charset.StandardCharsets.UTF_8));
            long version = manifest.getLong("versionCode");
            if (!BuildConfig.APPLICATION_ID.equals(manifest.getString("package")) || version <= 0) throw new InvalidUpdate();
            long installed = installedVersion(context);
            if (version <= installed) {
                attempt.latest = true; ready = null; readyVersion = 0;
                return;
            }
            long length = manifest.getLong("size");
            String expected = manifest.getString("sha256").toLowerCase(Locale.ROOT);
            URI download = endpoint.resolve(manifest.getString("url"));
            if (length <= 0 || length > MAX_APK || !expected.matches("[a-f0-9]{64}")
                    || !UpdatePolicy.sameOrigin(endpoint, download)) throw new InvalidUpdate();
            attempt.version = version;
            attempt.updateAvailable = shouldOffer(context, version, attempt.manual);
            File directory = new File(context.getFilesDir(), "cache/mara-updates");
            if (!directory.exists() && !directory.mkdirs()) throw new java.io.IOException();
            cleanInstalledFiles(context, directory, installed);
            File apk = new File(directory, "update-" + version + ".apk");
            partial = new File(directory, "update-" + version + ".part");
            if (!(apk.isFile() && apk.length() == length && expected.equals(digest(apk)) && validPackage(context, apk, version))) {
                attempt.phase = Phase.DOWNLOAD;
                String name = manifest.optString("versionName", "");
                if (name.length() > 40 || name.contains("\n") || name.contains("\r")) name = "";
                String title = text("Загружаю обновление", "Downloading update") + (name.isEmpty() ? "" : " " + name);
                progress(attempt, title, 0);
                HttpURLConnection connection = connect(download);
                long started = SystemClock.elapsedRealtime();
                try (InputStream source = connection.getInputStream(); FileOutputStream target = new FileOutputStream(partial)) {
                    byte[] buffer = new byte[65536];
                    long total = 0;
                    int count, shown = -1;
                    while ((count = source.read(buffer)) != -1) {
                        total += count;
                        if (total > length) throw new InvalidUpdate();
                        if (SystemClock.elapsedRealtime() - started > 10L * 60 * 1000) throw new SocketTimeoutException();
                        target.write(buffer, 0, count);
                        int percent = (int) (total * 100 / length);
                        if (percent != shown) {
                            shown = percent;
                            progress(attempt, title + "\n" + AndroidUtilities.formatFileSize(total)
                                    + text(" из ", " of ") + AndroidUtilities.formatFileSize(length), percent);
                        }
                    }
                    if (total != length) throw new java.io.IOException();
                    target.getFD().sync();
                } finally { connection.disconnect(); }
                attempt.phase = Phase.VERIFY;
                progress(attempt, text("Проверяю файл обновления…", "Verifying the update…"), 100);
                if (!expected.equals(digest(partial)) || !validPackage(context, partial, version)) throw new InvalidUpdate();
                if (apk.exists() && !apk.delete()) throw new java.io.IOException();
                if (!partial.renameTo(apk)) throw new java.io.IOException();
            }
            attempt.apk = apk; ready = apk; readyVersion = version;
        } catch (Exception error) {
            if (error instanceof InvalidUpdate) {
                attempt.error = text("Не удалось проверить обновление. Попробуй загрузить его заново.",
                        "The update could not be verified. Try downloading it again.");
            } else if (attempt.phase == Phase.CHECK) {
                attempt.error = text("Не удалось связаться с сервером обновлений. Проверь подключение Amnezia/VPN и повтори проверку.",
                        "Could not reach the update server. Check your Amnezia/VPN connection and try again.");
            } else {
                attempt.error = text("Загрузка обновления не завершилась. Проверь соединение и повтори загрузку.",
                        "The update download did not finish. Check your connection and try again.");
            }
        } finally {
            if (partial != null && partial.exists()) partial.delete();
            completed = attempt;
            active.compareAndSet(attempt, null);
            AndroidUtilities.runOnUIThread(() -> finish(attempt));
        }
    }

    private static void progress(Attempt attempt, String status, int percent) {
        attempt.status = status; attempt.percent = percent;
        if (attempt.uiQueued.compareAndSet(false, true)) AndroidUtilities.runOnUIThread(() -> {
            attempt.uiQueued.set(false);
            if (active.get() == attempt) showProgress(attempt);
        }, 100);
    }

    private static void cleanInstalledFiles(Context context, File directory, long installed) {
        File[] files = directory.listFiles();
        if (files == null) return;
        for (File file : files) {
            String name = file.getName();
            if (!file.isFile()) continue;
            if (name.matches("update-[0-9]+\\.part")) { file.delete(); continue; }
            if (!name.matches("update-[0-9]+\\.apk") && !"TG-Mara.apk".equals(name)) continue;
            try {
                PackageInfo info = context.getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(), 0);
                long version = info == null ? Long.MAX_VALUE : Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
                if (info != null && context.getPackageName().equals(info.packageName) && version <= installed) file.delete();
            } catch (RuntimeException ignored) {}
        }
    }

    private static Activity foreground() {
        Activity activity = LaunchActivity.instance;
        return activity == null || activity.isFinishing() || activity.isDestroyed() || ApplicationLoader.mainInterfacePaused ? null : activity;
    }

    private static void showProgress(Attempt attempt) {
        Activity activity = foreground();
        if (activity == null || active.get() != attempt || attempt.hidden || !attempt.manual && !attempt.updateAvailable) return;
        if (progressDialog == null || progressOwner != activity || progressAttempt != attempt || !progressDialog.isShowing()) {
            dismissProgress();
            AlertDialog dialog = new AlertDialog.Builder(activity, AlertDialog.ALERT_TYPE_LOADING, null)
                    .setTitle(activity.getApplicationInfo().loadLabel(activity.getPackageManager()))
                    .setMessage(attempt.status)
                    .setNegativeButton(text("Скрыть", "Hide"), (d, which) -> attempt.hidden = true).create();
            dialog.setOnDismissListener(d -> {
                if (progressDialog == dialog) {
                    attempt.hidden = true;
                    progressDialog = null; progressOwner = null; progressAttempt = null;
                }
            });
            try {
                progressDialog = dialog; progressOwner = activity; progressAttempt = attempt;
                dialog.show();
            } catch (RuntimeException error) { progressDialog = null; progressOwner = null; progressAttempt = null; }
        }
        if (progressDialog != null && progressAttempt == attempt) {
            progressDialog.setMessage(attempt.status); progressDialog.setProgress(attempt.percent);
        }
    }

    private static void dismissProgress() {
        AlertDialog dialog = progressDialog;
        progressDialog = null; progressOwner = null; progressAttempt = null;
        if (dialog != null) try { dialog.dismiss(); } catch (RuntimeException ignored) {}
    }

    private static void finish(Attempt attempt) {
        if (progressAttempt == attempt) dismissProgress();
        if (active.get() != null || completed != attempt || foreground() == null) return;
        if (attempt.error != null) {
            if (attempt.manual) showResult(attempt.error, true);
            else if (lastAutomaticError == 0 || SystemClock.elapsedRealtime() - lastAutomaticError > 300_000) {
                lastAutomaticError = SystemClock.elapsedRealtime();
                Toast.makeText(ApplicationLoader.applicationContext, attempt.error, Toast.LENGTH_LONG).show();
            }
        } else if (attempt.latest) {
            if (attempt.manual) showResult(text("Установлена последняя версия: ", "You have the latest version: ") + BuildConfig.VERSION_NAME, false);
        } else if (attempt.apk != null) offer(attempt.apk, attempt.version, attempt.manual);
    }

    private static void showResult(String message, boolean retry) {
        Activity activity = foreground();
        if (activity == null) return;
        AlertDialog.Builder builder = new AlertDialog.Builder(activity)
                .setTitle(activity.getApplicationInfo().loadLabel(activity.getPackageManager())).setMessage(message);
        if (retry) builder.setPositiveButton(text("Повторить", "Retry"), (d, which) -> check(true))
                .setNegativeButton(text("Закрыть", "Close"), null);
        else builder.setPositiveButton(text("Понятно", "OK"), null);
        builder.show();
    }

    private static boolean shouldOffer(Context context, long version, boolean force) {
        SharedPreferences saved = context.getSharedPreferences("mara_updates", Context.MODE_PRIVATE);
        return UpdatePolicy.shouldOffer(force, version, saved.getLong("prompt_version", 0),
                saved.getLong("prompt_time", 0), System.currentTimeMillis(), saved.getLong("prompt_delay", 300_000));
    }

    private static void rememberPrompt(Context context, long version, long delay) {
        context.getSharedPreferences("mara_updates", Context.MODE_PRIVATE).edit().putLong("prompt_version", version)
                .putLong("prompt_time", System.currentTimeMillis()).putLong("prompt_delay", delay).apply();
    }

    private static void offer(File apk, long version, boolean force) {
        Activity activity = foreground();
        if (activity == null || !apk.isFile() || !shouldOffer(activity, version, force)) return;
        if (offerDialog != null && offerOwner == activity && offeredVersion == version && offerDialog.isShowing()) return;
        if (offerDialog != null) try { offerDialog.dismiss(); } catch (RuntimeException ignored) {}
        AlertDialog prompt = new AlertDialog.Builder(activity)
                .setTitle(activity.getApplicationInfo().loadLabel(activity.getPackageManager()))
                .setMessage(readyDescription(activity, apk))
                .setPositiveButton(text("Установить", "Install"), (d, which) -> install(activity, apk, version))
                .setNegativeButton(text("Позже", "Later"), (d, which) -> rememberPrompt(activity, version, 6L * 60 * 60 * 1000)).create();
        prompt.setOnDismissListener(d -> { if (offerDialog == prompt) { offerDialog = null; offerOwner = null; } });
        try {
            offerDialog = prompt; offerOwner = activity; offeredVersion = version;
            prompt.show(); rememberPrompt(activity, version, 300_000);
        } catch (RuntimeException error) { offerDialog = null; offerOwner = null; }
    }

    private static String readyDescription(Context context, File apk) {
        PackageInfo candidate = context.getPackageManager().getPackageArchiveInfo(apk.getAbsolutePath(), 0);
        return text("Готова версия ", "Version ready: ") + (candidate == null ? "" : candidate.versionName) + "\n"
                + text("Установлена версия ", "Installed version: ") + BuildConfig.VERSION_NAME;
    }

    private static void resumeInstallation(File apk, long version) {
        Activity activity = foreground();
        if (activity == null) { pendingInstall = true; return; }
        if (Build.VERSION.SDK_INT < 26 || activity.getPackageManager().canRequestPackageInstalls()) install(activity, apk, version);
        else new AlertDialog.Builder(activity)
                .setTitle(activity.getApplicationInfo().loadLabel(activity.getPackageManager()))
                .setMessage(text("Разреши этому приложению устанавливать обновления в настройках Android.",
                        "Allow this app to install updates in Android settings."))
                .setPositiveButton(text("Разрешить", "Allow"), (d, which) -> install(activity, apk, version))
                .setNegativeButton(text("Позже", "Later"), null).show();
    }

    private static void install(Activity activity, File apk, long version) {
        try {
            if (!apk.isFile() || version <= installedVersion(activity)) { check(true); return; }
            ready = apk; readyVersion = version;
            if (Build.VERSION.SDK_INT >= 26 && !activity.getPackageManager().canRequestPackageInstalls()) {
                pendingInstall = true;
                activity.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName())));
                return;
            }
            pendingInstall = false;
            Uri file = FileProvider.getUriForFile(activity, activity.getPackageName() + ".provider", apk);
            activity.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(file, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
        } catch (Exception error) {
            pendingInstall = false;
            showResult(text("Не удалось открыть установщик Android. Попробуй ещё раз.",
                    "Could not open the Android installer. Try again."), true);
        }
    }

    private static HttpURLConnection connect(URI uri) throws Exception {
        if (!UpdatePolicy.allowedTransport(uri)) throw new InvalidUpdate();
        HttpURLConnection connection = (HttpURLConnection) uri.toURL().openConnection();
        connection.setInstanceFollowRedirects(false);
        connection.setConnectTimeout(10000); connection.setReadTimeout(30000); connection.setUseCaches(false);
        try {
            if (connection.getResponseCode() != 200) throw new java.io.IOException();
            return connection;
        } catch (Exception error) { connection.disconnect(); throw error; }
    }

    private static byte[] read(URI uri, int maximum) throws Exception {
        HttpURLConnection connection = connect(uri);
        try (InputStream source = connection.getInputStream(); ByteArrayOutputStream target = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096]; int count;
            while ((count = source.read(buffer)) != -1) {
                if (target.size() + count > maximum) throw new InvalidUpdate();
                target.write(buffer, 0, count);
            }
            return target.toByteArray();
        } finally { connection.disconnect(); }
    }

    private static long installedVersion(Context context) throws Exception {
        PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    private static boolean validPackage(Context context, File apk, long version) throws Exception {
        int flags = Build.VERSION.SDK_INT >= 28 ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageManager manager = context.getPackageManager();
        PackageInfo candidate = manager.getPackageArchiveInfo(apk.getAbsolutePath(), flags);
        PackageInfo installed = manager.getPackageInfo(context.getPackageName(), flags);
        if (candidate == null || !context.getPackageName().equals(candidate.packageName)) return false;
        long found = Build.VERSION.SDK_INT >= 28 ? candidate.getLongVersionCode() : candidate.versionCode;
        if (!UpdatePolicy.versionAllowed(context.getPackageName(), installedVersion(context), candidate.packageName, found, version)) return false;
        Signature[] wanted = signatures(installed), received = signatures(candidate);
        if (wanted == null || received == null) return false;
        byte[][] expected = new byte[wanted.length][], actual = new byte[received.length][];
        for (int i = 0; i < wanted.length; i++) expected[i] = wanted[i].toByteArray();
        for (int i = 0; i < received.length; i++) actual[i] = received[i].toByteArray();
        return UpdatePolicy.sameSignatures(expected, actual);
    }

    private static Signature[] signatures(PackageInfo info) {
        return Build.VERSION.SDK_INT >= 28 ? info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners() : info.signatures;
    }

    private static String digest(File file) throws Exception {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        try (InputStream stream = new FileInputStream(file)) {
            byte[] buffer = new byte[65536]; int count;
            while ((count = stream.read(buffer)) != -1) sha.update(buffer, 0, count);
        }
        StringBuilder result = new StringBuilder();
        for (byte value : sha.digest()) result.append(String.format(Locale.ROOT, "%02x", value & 255));
        return result.toString();
    }

    private static String text(String ru, String en) {
        return "ru".equals(org.telegram.messenger.LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en;
    }
    private MaraUpdater() {}
}
