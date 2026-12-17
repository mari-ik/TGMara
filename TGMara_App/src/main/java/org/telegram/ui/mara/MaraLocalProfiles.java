package org.telegram.ui.mara;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Looper;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;

public final class MaraLocalProfiles {
    public static final class Quiet {
        public final int mode, days, start, end;
        public Quiet(int mode, int days, int start, int end) {
            this.mode = Math.max(0, Math.min(2, mode));
            this.days = days & 127;
            this.start = Math.max(0, Math.min(1439, start));
            this.end = Math.max(0, Math.min(1439, end));
        }
        public boolean activeNow() { return mode == 1 || mode == 2 && days != 0 && MaraQuietHours.active(mode, days, start, end, Calendar.getInstance()); }
    }

    public static final class Profile {
        public final String id, name;
        public final Set<Long> chatIds, spaceIds;
        public final String avatarPath;
        public final int color, quietMode, quietDays, quietStart, quietEnd;
        private Profile(String id, String name, Collection<Long> chats, Collection<Long> spaces,
                int color, String avatarPath, int quietMode, int quietDays, int quietStart, int quietEnd) {
            this.id = id;
            this.name = name;
            chatIds = clean(chats, false);
            spaceIds = clean(spaces, true);
            this.color = color == 0 ? defaultColor(id) : color | 0xff000000;
            this.avatarPath = avatarPath == null ? "" : avatarPath;
            this.quietMode = Math.max(0, Math.min(2, quietMode));
            this.quietDays = quietDays & 127;
            this.quietStart = Math.max(0, Math.min(1439, quietStart));
            this.quietEnd = Math.max(0, Math.min(1439, quietEnd));
        }
        private static Set<Long> clean(Collection<Long> values, boolean spaces) {
            LinkedHashSet<Long> result = new LinkedHashSet<>();
            if (values != null) for (Long value : values) if (value != null && value != 0 && (!spaces || value < 0)) result.add(value);
            return Collections.unmodifiableSet(result);
        }
    }

    private static final class State {
        final long userId;
        final SharedPreferences preferences;
        final LinkedHashMap<String, Profile> profiles = new LinkedHashMap<>();
        Map<Long, Long> memberships = Collections.emptyMap();
        final HashMap<Long, int[]> colorCache = new HashMap<>();
        Quiet mainQuiet = new Quiet(0, 127, 1320, 480);
        String active = "";
        State(long userId) {
            this.userId = userId;
            preferences = ApplicationLoader.applicationContext.getSharedPreferences("mara_local_profiles_" + userId, Context.MODE_PRIVATE);
            try {
                JSONObject data = new JSONObject(preferences.getString("state", "{}"));
                JSONObject quiet = data.optJSONObject("mainQuiet");
                if (quiet != null) mainQuiet = new Quiet(quiet.optInt("mode", 0), quiet.optInt("days", 127),
                        quiet.optInt("start", 1320), quiet.optInt("end", 480));
                JSONArray rows = data.optJSONArray("profiles");
                if (rows != null) for (int i = 0; i < rows.length(); i++) {
                    JSONObject row = rows.optJSONObject(i);
                    if (row == null) continue;
                    String id = row.optString("id", ""), name = row.optString("name", "").trim();
                    if (id.isEmpty() || name.isEmpty()) continue;
                    profiles.put(id, new Profile(id, name, ids(row.optJSONArray("chats")), ids(row.optJSONArray("spaces")),
                            row.optInt("color", 0), localAvatar(userId, row.optString("avatar", "")),
                            row.optInt("quietMode", 0), row.optInt("quietDays", 127),
                            row.optInt("quietStart", 1320), row.optInt("quietEnd", 480)));
                }
                String selected = data.optString("active", "");
                if (profiles.containsKey(selected)) active = selected;
                JSONArray links = data.optJSONArray("memberships");
                HashMap<Long, Long> restored = new HashMap<>();
                if (links != null) for (int i = 0; i < links.length(); i++) {
                    JSONArray pair = links.optJSONArray(i);
                    if (pair != null && pair.length() == 2 && pair.optLong(0) != 0 && pair.optLong(1) < 0)
                        restored.put(pair.optLong(0), pair.optLong(1));
                }
                memberships = Collections.unmodifiableMap(restored);
            } catch (JSONException ignored) { }
        }
        void persist() {
            try {
                JSONObject data = new JSONObject();
                JSONArray rows = new JSONArray();
                for (Profile profile : profiles.values()) {
                    JSONObject row = new JSONObject();
                    row.put("id", profile.id).put("name", profile.name);
                    row.put("chats", new JSONArray(profile.chatIds)).put("spaces", new JSONArray(profile.spaceIds));
                    row.put("color", profile.color).put("avatar", profile.avatarPath);
                    row.put("quietMode", profile.quietMode).put("quietDays", profile.quietDays)
                            .put("quietStart", profile.quietStart).put("quietEnd", profile.quietEnd);
                    rows.put(row);
                }
                JSONArray links = new JSONArray();
                for (Map.Entry<Long, Long> link : memberships.entrySet())
                    links.put(new JSONArray().put(link.getKey()).put(link.getValue()));
                data.put("active", active).put("profiles", rows).put("memberships", links);
                data.put("mainQuiet", new JSONObject().put("mode", mainQuiet.mode).put("days", mainQuiet.days)
                        .put("start", mainQuiet.start).put("end", mainQuiet.end));
                colorCache.clear();
                preferences.edit().putString("state", data.toString()).apply();
            } catch (JSONException error) { throw new IllegalStateException("Could not save local profiles", error); }
        }
    }

    private static final HashMap<Integer, State> states = new HashMap<>();
    private static final HashMap<Integer, LinkedHashMap<Runnable, Long>> listeners = new HashMap<>();
    private MaraLocalProfiles() { }

    private static State state(int account) {
        long userId = UserConfig.getInstance(account).getClientUserId();
        State value = states.get(account);
        if (value == null || value.userId != userId) {
            value = new State(userId);
            states.put(account, value);
        }
        return value;
    }

    private static synchronized Profile active(int account) {
        State value = state(account);
        return value.profiles.get(value.active);
    }

    public static synchronized List<Profile> profiles(int account) { return new ArrayList<>(state(account).profiles.values()); }
    public static Profile activeProfile(int account) { return active(account); }
    public static synchronized Quiet quiet(int account, String id) {
        State value = state(account);
        if (id == null || id.isEmpty()) return value.mainQuiet;
        Profile profile = value.profiles.get(id);
        return profile == null ? new Quiet(0, 127, 1320, 480)
                : new Quiet(profile.quietMode, profile.quietDays, profile.quietStart, profile.quietEnd);
    }

    public static boolean setQuiet(int account, long expectedUserId, String id, Quiet quiet) {
        synchronized (MaraLocalProfiles.class) {
            State value = state(account);
            if (quiet == null || expectedUserId == 0 || value.userId != expectedUserId
                    || UserConfig.getInstance(account).getClientUserId() != expectedUserId) return false;
            if (id == null || id.isEmpty()) value.mainQuiet = quiet;
            else {
                Profile profile = value.profiles.get(id);
                if (profile == null) return false;
                value.profiles.put(id, new Profile(profile.id, profile.name, profile.chatIds, profile.spaceIds,
                        profile.color, profile.avatarPath, quiet.mode, quiet.days, quiet.start, quiet.end));
            }
            value.persist();
        }
        notifyChanged(account, expectedUserId);
        return true;
    }

    public static synchronized boolean hasQuietSchedule(int account) {
        if (UserConfig.getInstance(account).getClientUserId() == 0) return false;
        State value = state(account);
        if (value.mainQuiet.mode == 2) return true;
        for (Profile profile : value.profiles.values()) if (profile.quietMode == 2) return true;
        return false;
    }
    public static synchronized String activeId(int account) { return state(account).active; }
    public static boolean isAll(int account) { return active(account) == null; }
    public static String activeName(int account) {
        Profile value = active(account);
        return value == null ? ("ru".equals(LocaleController.getInstance().getCurrentLocale().getLanguage()) ? "Основной" : "Main") : value.name;
    }

    public static Profile save(int account, String id, String name, Collection<Long> chats, Collection<Long> spaces) {
        Profile previous;
        synchronized (MaraLocalProfiles.class) { previous = state(account).profiles.get(id); }
        return save(account, id, name, chats, spaces, previous == null ? 0 : previous.color,
                previous == null ? "" : previous.avatarPath, previous == null ? 0 : previous.quietMode,
                previous == null ? 127 : previous.quietDays, previous == null ? 1320 : previous.quietStart,
                previous == null ? 480 : previous.quietEnd);
    }

    public static Profile save(int account, String id, String name, Collection<Long> chats, Collection<Long> spaces,
            int color, String avatarPath, int quietMode, int quietDays, int quietStart, int quietEnd) {
        if (name == null || name.trim().isEmpty()) return null;
        Profile result;
        long userId;
        synchronized (MaraLocalProfiles.class) {
            State value = state(account);
            if (value.userId == 0) return null;
            userId = value.userId;
            if (id == null || id.isEmpty()) id = UUID.randomUUID().toString();
            result = new Profile(id, name.trim(), chats, spaces, color, localAvatar(userId, avatarPath),
                    quietMode, quietDays, quietStart, quietEnd);
            value.profiles.put(id, result);
            value.persist();
        }
        notifyChanged(account, userId);
        return result;
    }

    public static void activate(int account, String id) {
        long userId;
        synchronized (MaraLocalProfiles.class) {
            State value = state(account);
            String selected = id != null && value.profiles.containsKey(id) ? id : "";
            if (selected.equals(value.active)) return;
            value.active = selected;
            userId = value.userId;
            value.persist();
        }
        notifyChanged(account, userId);
    }

    public static void delete(int account, String id) {
        long userId;
        synchronized (MaraLocalProfiles.class) {
            State value = state(account);
            if (id == null || value.profiles.remove(id) == null) return;
            if (id.equals(value.active)) value.active = "";
            userId = value.userId;
            value.persist();
        }
        notifyChanged(account, userId);
    }

    public static boolean allowsSpace(int account, long dialogId) {
        Profile value = active(account);
        return value == null || value.spaceIds.contains(dialogId);
    }

    public static boolean hasSpaceScope(int account) {
        Profile value = active(account);
        return value == null || !value.spaceIds.isEmpty();
    }

    public static boolean allowsDialog(int account, long dialogId) {
        Profile value = active(account);
        return value == null || includes(value, account, dialogId);
    }

    private static boolean includes(Profile value, int account, long dialogId) {
        if (value.chatIds.contains(dialogId) || value.spaceIds.contains(dialogId)) return true;
        if (value.spaceIds.isEmpty()) return false;
        MessagesController controller = MessagesController.getInstance(account);
        TLRPC.Dialog dialog = controller.dialogs_dict.get(dialogId);
        if (dialog != null && dialog.community_id != 0 && value.spaceIds.contains(-dialog.community_id)) return true;
        if (dialogId < 0) {
            TLRPC.Chat chat = controller.getChat(-dialogId);
            return chat != null && chat.linked_community_id != 0 && value.spaceIds.contains(-chat.linked_community_id);
        }
        TLRPC.User user = controller.getUser(dialogId);
        return user != null && user.linked_community_id != 0 && value.spaceIds.contains(-user.linked_community_id);
    }

    public static synchronized boolean isQuiet(int account, long dialogId) {
        if (dialogId == 0 || UserConfig.getInstance(account).getClientUserId() == 0) return false;
        State value = state(account);
        Calendar now = null;
        if (value.mainQuiet.mode == 1) return true;
        if (value.mainQuiet.mode == 2) {
            now = Calendar.getInstance();
            if (MaraQuietHours.active(2, value.mainQuiet.days, value.mainQuiet.start, value.mainQuiet.end, now)) return true;
        }
        for (Profile profile : value.profiles.values()) {
            if (profile.quietMode == 0 || !includesSnapshot(profile, value.memberships, dialogId)) continue;
            if (profile.quietMode == 1) return true;
            if (now == null) now = Calendar.getInstance();
            if (MaraQuietHours.active(profile.quietMode, profile.quietDays,
                    profile.quietStart, profile.quietEnd, now)) return true;
        }
        return false;
    }

    public static synchronized int[] colors(int account, long dialogId) {
        if (dialogId == 0 || UserConfig.getInstance(account).getClientUserId() == 0) return new int[0];
        State value = state(account);
        int[] cached = value.colorCache.get(dialogId);
        if (cached != null) return cached.clone();
        LinkedHashSet<Integer> colors = new LinkedHashSet<>();
        for (Profile profile : value.profiles.values()) {
            if (includesSnapshot(profile, value.memberships, dialogId)) colors.add(profile.color);
            if (colors.size() == 3) break;
        }
        int[] result = new int[colors.size()];
        int i = 0;
        for (int color : colors) result[i++] = color;
        if (value.colorCache.size() >= 2048) value.colorCache.clear();
        value.colorCache.put(dialogId, result);
        return result.clone();
    }

    private static boolean includesSnapshot(Profile profile, Map<Long, Long> memberships, long dialogId) {
        return profile.chatIds.contains(dialogId) || profile.spaceIds.contains(dialogId)
                || profile.spaceIds.contains(memberships.get(dialogId));
    }

    public static boolean refreshMembership(int account) {
        long userId = UserConfig.getInstance(account).getClientUserId();
        if (userId == 0) return false;
        if (Looper.myLooper() != Looper.getMainLooper()) {
            AndroidUtilities.runOnUIThread(() -> {
                if (UserConfig.getInstance(account).getClientUserId() == userId) refreshMembership(account);
            });
            return false;
        }
        MessagesController controller = MessagesController.getInstance(account);
        HashMap<Long, Long> links;
        synchronized (MaraLocalProfiles.class) { links = new HashMap<>(state(account).memberships); }
        for (int i = 0; i < controller.dialogs_dict.size(); i++) {
            TLRPC.Dialog dialog = controller.dialogs_dict.valueAt(i);
            long community = dialog.community_id;
            boolean known = community != 0;
            if (dialog.id < 0) {
                TLRPC.Chat chat = controller.getChat(-dialog.id);
                known |= chat != null;
                if (community == 0 && chat != null) community = chat.linked_community_id;
            } else {
                TLRPC.User user = controller.getUser(dialog.id);
                known |= user != null;
                if (community == 0 && user != null) community = user.linked_community_id;
            }
            if (community > 0) links.put(dialog.id, -community); else if (known) links.remove(dialog.id);
        }
        synchronized (MaraLocalProfiles.class) {
            State value = state(account);
            if (value.userId != userId || links.equals(value.memberships)) return false;
            value.memberships = Collections.unmodifiableMap(links);
            value.persist();
            return true;
        }
    }

    public static int defaultColor(String id) {
        int[] palette = {0xff8c79ed, 0xff5d9cdb, 0xff65ad96, 0xffc48ab5, 0xffd5a362, 0xff8c9cd0};
        return palette[(id == null ? 0 : id.hashCode() & 0x7fffffff) % palette.length];
    }

    private static String localAvatar(long userId, String path) {
        if (userId == 0 || path == null || path.isEmpty()) return "";
        try {
            File directory = new File(ApplicationLoader.applicationContext.getFilesDir(), "mara/profile_avatars/" + userId).getCanonicalFile();
            File photo = new File(path).getCanonicalFile();
            return photo.isFile() && photo.getPath().startsWith(directory.getPath() + File.separator) ? photo.getPath() : "";
        } catch (IOException | SecurityException ignored) { return ""; }
    }

    public static synchronized void addListener(int account, Runnable listener) {
        if (listener == null) return;
        LinkedHashMap<Runnable, Long> values = listeners.get(account);
        if (values == null) { values = new LinkedHashMap<>(); listeners.put(account, values); }
        values.put(listener, UserConfig.getInstance(account).getClientUserId());
    }

    public static synchronized void removeListener(int account, Runnable listener) {
        LinkedHashMap<Runnable, Long> values = listeners.get(account);
        if (values == null) return;
        values.remove(listener);
        if (values.isEmpty()) listeners.remove(account);
    }

    private static void notifyChanged(int account, long userId) {
        AndroidUtilities.runOnUIThread(() -> {
            if (UserConfig.getInstance(account).getClientUserId() != userId) return;
            refreshMembership(account);
            ArrayList<Runnable> callbacks;
            synchronized (MaraLocalProfiles.class) {
                LinkedHashMap<Runnable, Long> values = listeners.get(account);
                callbacks = new ArrayList<>();
                if (values != null) for (java.util.Map.Entry<Runnable, Long> entry : values.entrySet()) {
                    if (entry.getValue() == userId) callbacks.add(entry.getKey());
                }
            }
            for (Runnable callback : callbacks) callback.run();
        });
    }

    private static ArrayList<Long> ids(JSONArray values) {
        ArrayList<Long> result = new ArrayList<>();
        if (values != null) for (int i = 0; i < values.length(); i++) {
            long id = values.optLong(i, 0);
            if (id != 0) result.add(id);
        }
        return result;
    }
}
