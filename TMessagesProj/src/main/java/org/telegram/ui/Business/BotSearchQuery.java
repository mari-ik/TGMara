package org.telegram.ui.Business;

import java.net.URI;
import java.util.Locale;

public final class BotSearchQuery {
    public final String text;
    public final String username;

    private BotSearchQuery(String text, String username) {
        this.text = text;
        this.username = username;
    }

    public static BotSearchQuery parse(String input) {
        String text = input == null ? "" : input.trim();
        String lowerText = text.toLowerCase(Locale.US);
        String username = text;
        if (username.startsWith("@")) username = username.substring(1);
        if (lowerText.startsWith("tg://") || text.matches("(?i)^(https?://)?(t\\.me|telegram\\.me|telegram\\.dog)/.*")) {
            try {
                URI uri = URI.create(lowerText.startsWith("tg://") || text.contains("://") ? text : "https://" + text);
                if ("tg".equalsIgnoreCase(uri.getScheme()) && "resolve".equalsIgnoreCase(uri.getHost())) {
                    username = null;
                    if (uri.getRawQuery() != null) {
                        for (String part : uri.getRawQuery().split("&")) {
                            if (part.startsWith("domain=")) username = part.substring(7);
                        }
                    }
                } else {
                    String host = uri.getHost();
                    if (host == null || !(host.equalsIgnoreCase("t.me") || host.equalsIgnoreCase("telegram.me") || host.equalsIgnoreCase("telegram.dog"))) {
                        return new BotSearchQuery(text, null);
                    }
                    username = uri.getPath();
                    if (username != null && username.startsWith("/")) username = username.substring(1);
                    if (username != null && username.endsWith("/")) username = username.substring(0, username.length() - 1);
                }
            } catch (IllegalArgumentException ignored) {
                return new BotSearchQuery(text, null);
            }
        }
        if (username != null && username.matches("[A-Za-z0-9_]{1,32}")) {
            username = username.toLowerCase(Locale.US);
            return new BotSearchQuery(username, username);
        }
        return new BotSearchQuery(text, null);
    }
}
