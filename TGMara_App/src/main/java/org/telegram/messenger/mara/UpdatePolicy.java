package org.telegram.messenger.mara;

import java.net.URI;
import java.util.Arrays;

public final class UpdatePolicy {
    public static boolean shouldOffer(boolean force, long candidateVersion, long lastVersion,
                                      long lastTime, long now, long delay) {
        return force || candidateVersion != lastVersion || now < lastTime || now - lastTime >= delay;
    }

    public static boolean allowedTransport(URI uri) {
        if (uri == null || uri.getHost() == null || uri.getUserInfo() != null || uri.getFragment() != null) return false;
        return "https".equalsIgnoreCase(uri.getScheme())
                || "http".equalsIgnoreCase(uri.getScheme()) && "172.29.172.1".equals(uri.getHost());
    }

    public static boolean sameOrigin(URI first, URI second) {
        return allowedTransport(first) && allowedTransport(second)
                && first.getScheme().equalsIgnoreCase(second.getScheme())
                && first.getHost().equalsIgnoreCase(second.getHost()) && first.getPort() == second.getPort();
    }

    public static boolean versionAllowed(String installedPackage, long installedVersion,
                                         String candidatePackage, long candidateVersion, long announcedVersion) {
        return installedPackage != null && installedPackage.equals(candidatePackage)
                && candidateVersion == announcedVersion && candidateVersion > installedVersion;
    }

    public static boolean sameSignatures(byte[][] installed, byte[][] candidate) {
        if (installed == null || candidate == null || installed.length == 0 || installed.length != candidate.length) return false;
        boolean[] used = new boolean[candidate.length];
        for (byte[] signature : installed) {
            if (signature == null || signature.length == 0) return false;
            boolean present = false;
            for (int index = 0; index < candidate.length; index++) {
                if (!used[index] && Arrays.equals(signature, candidate[index])) {
                    used[index] = true;
                    present = true;
                    break;
                }
            }
            if (!present) return false;
        }
        return true;
    }

    private UpdatePolicy() {}
}
