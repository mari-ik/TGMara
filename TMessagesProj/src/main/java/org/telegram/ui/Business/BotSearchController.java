package org.telegram.ui.Business;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLRPC;

import java.util.ArrayList;
import java.util.LinkedHashMap;

public final class BotSearchController {
    private final int account;
    private final long accountUserId;
    private final Runnable changed;
    private final ArrayList<Integer> requests = new ArrayList<>();
    private final ArrayList<TLRPC.User> bots = new ArrayList<>();
    private int generation;
    private boolean loading;
    private String error;
    private boolean resolvedNonBot;
    private TLRPC.User resolvedBot;

    public BotSearchController(int account, Runnable changed) {
        this.account = account;
        accountUserId = UserConfig.getInstance(account).getClientUserId();
        this.changed = changed;
    }

    public ArrayList<TLRPC.User> getBots() { return bots; }
    public boolean isLoading() { return loading; }
    public String getError() { return error; }
    public boolean isResolvedNonBot() { return resolvedNonBot; }
    public TLRPC.User getResolvedBot() { return resolvedBot; }

    public void clear() {
        cancel();
        bots.clear();
        error = null;
        resolvedNonBot = false;
        resolvedBot = null;
    }

    public void cancel() {
        generation++;
        for (int id : requests) ConnectionsManager.getInstance(account).cancelRequest(id, true);
        requests.clear();
        loading = false;
    }

    public void search(String input) {
        clear();
        BotSearchQuery query = BotSearchQuery.parse(input);
        if (query.text.isEmpty()) { changed.run(); return; }
        final int requestGeneration = generation;
        final int[] pending = { query.username == null ? 1 : 2 };
        final String[] failure = { null };
        final boolean[] nonBot = { false };
        final LinkedHashMap<Long, TLRPC.User> found = new LinkedHashMap<>();
        final TLRPC.User[] exact = { null };
        loading = true;
        Runnable complete = () -> {
            if (!isCurrent(requestGeneration) || --pending[0] != 0) return;
            loading = false;
            requests.clear();
            bots.clear();
            if (exact[0] != null) bots.add(exact[0]);
            resolvedBot = exact[0];
            for (TLRPC.User user : found.values()) if (exact[0] == null || user.id != exact[0].id) bots.add(user);
            error = bots.isEmpty() ? failure[0] : null;
            resolvedNonBot = bots.isEmpty() && nonBot[0];
            changed.run();
        };
        TLRPC.TL_contacts_search search = new TLRPC.TL_contacts_search();
        search.bots = true;
        search.q = query.text;
        search.limit = 50;
        requests.add(ConnectionsManager.getInstance(account).sendRequest(search, (response, rpcError) -> AndroidUtilities.runOnUIThread(() -> {
            if (!isCurrent(requestGeneration)) return;
            if (response instanceof TLRPC.TL_contacts_found) {
                TLRPC.TL_contacts_found result = (TLRPC.TL_contacts_found) response;
                cache(result.users, result.chats);
                for (TLRPC.User user : result.users) if (user.bot && !user.deleted) found.put(user.id, user);
            } else if (rpcError != null) failure[0] = rpcError.text;
            else failure[0] = "UNKNOWN_ERROR";
            complete.run();
        })));
        if (query.username != null) {
            TLRPC.TL_contacts_resolveUsername resolve = new TLRPC.TL_contacts_resolveUsername();
            resolve.username = query.username;
            requests.add(ConnectionsManager.getInstance(account).sendRequest(resolve, (response, rpcError) -> AndroidUtilities.runOnUIThread(() -> {
                if (!isCurrent(requestGeneration)) return;
                if (response instanceof TLRPC.TL_contacts_resolvedPeer) {
                    TLRPC.TL_contacts_resolvedPeer result = (TLRPC.TL_contacts_resolvedPeer) response;
                    cache(result.users, result.chats);
                    for (TLRPC.User user : result.users) {
                        if (result.peer != null && user.id == result.peer.user_id) {
                            if (user.bot && !user.deleted) exact[0] = user;
                            else nonBot[0] = true;
                        }
                    }
                    if (result.peer == null || result.peer.user_id == 0) nonBot[0] = true;
                } else if (rpcError != null && !"USERNAME_NOT_OCCUPIED".equals(rpcError.text)) failure[0] = rpcError.text;
                else if (rpcError == null) failure[0] = "UNKNOWN_ERROR";
                complete.run();
            })));
        }
        changed.run();
    }

    private boolean isCurrent(int requestGeneration) {
        return generation == requestGeneration && UserConfig.getInstance(account).getClientUserId() == accountUserId;
    }

    private void cache(ArrayList<TLRPC.User> users, ArrayList<TLRPC.Chat> chats) {
        MessagesController.getInstance(account).putUsers(users, false);
        MessagesController.getInstance(account).putChats(chats, false);
        MessagesStorage.getInstance(account).putUsersAndChats(users, chats, true, true);
    }
}
