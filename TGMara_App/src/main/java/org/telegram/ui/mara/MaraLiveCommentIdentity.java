package org.telegram.ui.mara;

final class MaraLiveCommentIdentity {
    private MaraLiveCommentIdentity() {}

    static boolean discussionRoot(long sourcePeer, int sourceId, long linkedGroup, long peer, int root,
                                  long forwardedPeer, int forwardedPost) {
        if (sourcePeer >= 0 || sourceId <= 0 || peer >= 0 || peer == sourcePeer || root <= 0) return false;
        return linkedGroup > 0 ? peer == -linkedGroup : forwardedPeer == sourcePeer && forwardedPost == sourceId;
    }

    static boolean sameThread(long expectedPeer, int root, long peer, int reply, int top) {
        return expectedPeer < 0 && root > 0 && peer == expectedPeer && (top != 0 ? top : reply) == root;
    }

    static boolean sameAck(int local, int oldId, int newId, long random, long receivedRandom) {
        return local < 0 && oldId == local && newId > 0 && random != 0 && (receivedRandom == 0 || receivedRandom == random);
    }
}
