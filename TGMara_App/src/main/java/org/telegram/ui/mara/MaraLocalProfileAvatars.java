package org.telegram.ui.mara;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.UUID;
import java.util.function.Consumer;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.ImageLocation;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.Utilities;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;

public final class MaraLocalProfileAvatars {
    private static final int REQUEST_CODE = 52315;
    private static final HashMap<BaseFragment, Request> requests = new HashMap<>();
    private MaraLocalProfileAvatars() {}

    private static final class Request implements NotificationCenter.NotificationCenterDelegate {
        final BaseFragment host;
        final int account;
        final long userId;
        final Consumer<String> callback;
        final Runnable abandoned;
        volatile boolean cancelled;
        boolean received, resumed, ready;
        String path;
        Request(BaseFragment host, Consumer<String> callback, Runnable abandoned) {
            this.host = host; this.callback = callback;
            this.abandoned = abandoned;
            account = host.getCurrentAccount();
            userId = host.getUserConfig().getClientUserId();
        }
        boolean valid() {
            return !cancelled && userId != 0 && !host.isFinished && host.getParentActivity() != null
                    && account == host.getCurrentAccount() && userId == host.getUserConfig().getClientUserId();
        }
        @Override public void didReceivedNotification(int id, int account, Object... args) {
            if (args.length >= 3 && args[0] instanceof Integer && args[1] instanceof Integer) {
                onActivityResult(host, (Integer) args[0], (Integer) args[1], args[2] instanceof Intent ? (Intent) args[2] : null);
            }
        }
    }

    static void pick(BaseFragment host, Consumer<String> callback, Runnable abandoned) {
        cancel(host);
        Request request = new Request(host, callback, abandoned);
        if (!request.valid()) return;
        requests.put(host, request);
        NotificationCenter.getGlobalInstance().addObserver(request, NotificationCenter.onActivityResultReceived);
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("image/*");
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try { host.startActivityForResult(intent, REQUEST_CODE); }
        catch (Exception error) {
            requests.remove(host);
            unsubscribe(request);
            failed(request);
        }
    }

    public static boolean onActivityResult(BaseFragment host, int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_CODE) return false;
        Request request = requests.get(host);
        if (request == null) return true;
        if (!request.valid()) { cancel(host); return true; }
        if (request.received) return true;
        request.received = true;
        unsubscribe(request);
        Uri uri = data == null ? null : data.getData();
        if (resultCode != Activity.RESULT_OK || uri == null) {
            ready(request, null);
            return true;
        }
        Utilities.globalQueue.postRunnable(() -> {
            File output = null;
            Bitmap bitmap = null, square = null;
            try {
                if (!request.valid()) {
                    AndroidUtilities.runOnUIThread(() -> { if (requests.get(host) == request) cancel(host); });
                    return;
                }
                bitmap = ImageLoader.loadBitmap(null, uri, 512, 512, true);
                if (bitmap == null) throw new IOException("Image unavailable");
                int edge = Math.min(bitmap.getWidth(), bitmap.getHeight());
                square = Bitmap.createBitmap(bitmap, (bitmap.getWidth() - edge) / 2, (bitmap.getHeight() - edge) / 2, edge, edge);
                File directory = directory(request.userId).getCanonicalFile();
                if (!directory.isDirectory() && !directory.mkdirs()) throw new IOException("Avatar directory unavailable");
                output = new File(directory, UUID.randomUUID() + ".jpg");
                try (FileOutputStream stream = new FileOutputStream(output)) {
                    if (!square.compress(Bitmap.CompressFormat.JPEG, 88, stream)) throw new IOException("Image unavailable");
                }
                output.setReadable(false, false);
                output.setWritable(false, false);
                output.setReadable(true, true);
                output.setWritable(true, true);
                final File result = output;
                AndroidUtilities.runOnUIThread(() -> {
                    if (requests.get(host) != request || !request.valid()) {
                        result.delete();
                        if (requests.get(host) == request) cancel(host);
                        return;
                    }
                    ready(request, result.getAbsolutePath());
                });
            } catch (Exception error) {
                if (output != null) output.delete();
                AndroidUtilities.runOnUIThread(() -> {
                    if (requests.get(host) != request) return;
                    if (request.valid()) {
                        Toast.makeText(host.getParentActivity(), text("Не удалось открыть фото", "Could not open the photo"), Toast.LENGTH_SHORT).show();
                        ready(request, null);
                    } else cancel(host);
                });
            } finally {
                if (square != null && square != bitmap) square.recycle();
                if (bitmap != null) bitmap.recycle();
            }
        });
        return true;
    }

    public static void cancel(BaseFragment host) {
        Request request = requests.remove(host);
        if (request != null) {
            request.cancelled = true;
            unsubscribe(request);
            discard(request.userId, request.path);
            if (request.abandoned != null) request.abandoned.run();
        }
    }

    public static void pause(BaseFragment host) {
        Request request = requests.get(host);
        if (request != null) request.resumed = false;
    }

    public static void resume(BaseFragment host) {
        Request request = requests.get(host);
        if (request == null) return;
        request.resumed = true;
        deliver(request);
    }

    private static void unsubscribe(Request request) {
        NotificationCenter.getGlobalInstance().removeObserver(request, NotificationCenter.onActivityResultReceived);
    }

    private static void ready(Request request, String path) {
        request.ready = true;
        request.path = path;
        deliver(request);
    }

    private static void deliver(Request request) {
        if (requests.get(request.host) != request) return;
        if (!request.valid()) { cancel(request.host); return; }
        if (!request.ready || !request.resumed) return;
        requests.remove(request.host);
        request.callback.accept(request.path);
    }

    private static void failed(Request request) {
        if (!request.valid()) return;
        Toast.makeText(request.host.getParentActivity(), text("Не удалось открыть фото", "Could not open the photo"), Toast.LENGTH_SHORT).show();
        request.callback.accept(null);
    }

    private static File directory(long userId) {
        return new File(ApplicationLoader.applicationContext.getFilesDir(), "mara/profile_avatars/" + userId);
    }

    static File localFile(long userId, String path) {
        if (userId == 0 || path == null || path.isEmpty()) return null;
        try {
            File file = new File(path).getCanonicalFile();
            return directory(userId).getCanonicalFile().equals(file.getParentFile()) && file.isFile() ? file : null;
        } catch (IOException ignored) { return null; }
    }

    static void discard(long userId, String path) {
        File file = localFile(userId, path);
        if (file != null) file.delete();
    }

    static void deleteUnused(BaseFragment host, String path) {
        if (host.getUserConfig().getClientUserId() == 0) return;
        for (MaraLocalProfiles.Profile profile : MaraLocalProfiles.profiles(host.getCurrentAccount())) {
            if (path != null && path.equals(profile.avatarPath)) return;
        }
        discard(host.getUserConfig().getClientUserId(), path);
    }

    static int[] palette(BaseFragment host) {
        int[] keys = {Theme.key_avatar_backgroundBlue, Theme.key_avatar_backgroundCyan, Theme.key_avatar_backgroundGreen,
                Theme.key_avatar_backgroundOrange, Theme.key_avatar_backgroundRed, Theme.key_avatar_backgroundPink,
                Theme.key_avatar_backgroundViolet};
        int[] colors = new int[keys.length];
        for (int i = 0; i < keys.length; i++) colors[i] = Theme.getColor(keys[i], host.getResourceProvider());
        return colors;
    }

    static BackupImageView main(BaseFragment host, int size) {
        BackupImageView image = image(host, size);
        TLRPC.User user = host.getUserConfig().getCurrentUser();
        AvatarDrawable fallback = new AvatarDrawable(host.getResourceProvider());
        fallback.setInfo(host.getCurrentAccount(), user);
        image.setForUserOrChat(user, fallback);
        return image;
    }

    static BackupImageView profile(BaseFragment host, MaraLocalProfiles.Profile profile, int size) {
        return draft(host, profile.id, profile.name, profile.color, profile.avatarPath, size);
    }

    static BackupImageView draft(BaseFragment host, String id, String name, int color, String path, int size) {
        BackupImageView image = image(host, size);
        AvatarDrawable fallback = new AvatarDrawable(host.getResourceProvider());
        fallback.setInfo(id == null ? 0 : id.hashCode(), name == null ? "" : name, null);
        fallback.setColor(color == 0 ? palette(host)[0] : color);
        File file = localFile(host.getUserConfig().getClientUserId(), path);
        if (file != null) image.setImage(ImageLocation.getForPath(file.getAbsolutePath()), "64_64", fallback, file);
        else image.setImageDrawable(fallback);
        return image;
    }

    private static BackupImageView image(BaseFragment host, int size) {
        BackupImageView image = new BackupImageView(host.getParentActivity());
        image.getImageReceiver().setCurrentAccount(host.getCurrentAccount());
        image.setRoundRadius(AndroidUtilities.dp(size / 2f));
        return image;
    }

    private static String text(String ru, String en) { return "ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? ru : en; }
}
