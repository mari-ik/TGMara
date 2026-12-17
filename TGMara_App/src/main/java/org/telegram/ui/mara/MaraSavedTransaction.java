package org.telegram.ui.mara;

final class MaraSavedTransaction {
    enum State { FORWARDING, SAVED, TAGGING, TAGGED, TAG_FAILED, SAVE_FAILED }
    final int account;
    final long selfId;
    final int sourceId;
    private int savedId;
    private State state = State.FORWARDING;

    MaraSavedTransaction(int account, long selfId) { this(account, selfId, 0); }
    MaraSavedTransaction(int account, long selfId, int sourceId) { this.account = account; this.selfId = selfId; this.sourceId = sourceId; }
    boolean acceptSaved(int account, long peer, int id) {
        return acceptSaved(account, peer, id, sourceId);
    }
    boolean acceptSaved(int account, long peer, int id, int sourceId) {
        if (state != State.FORWARDING || this.account != account || selfId != peer || id <= 0 || this.sourceId != sourceId) return false;
        savedId = id;
        state = State.SAVED;
        return true;
    }
    boolean beginTag(int account, long peer, int id) {
        if (this.account != account || peer != selfId || id != savedId
                || state != State.SAVED && state != State.TAG_FAILED) return false;
        state = State.TAGGING;
        return true;
    }
    boolean tagResult(boolean success) {
        if (state != State.TAGGING) return false;
        state = success ? State.TAGGED : State.TAG_FAILED;
        return true;
    }
    void saveFailed() { if (state == State.FORWARDING) state = State.SAVE_FAILED; }
    State state() { return state; }
}
