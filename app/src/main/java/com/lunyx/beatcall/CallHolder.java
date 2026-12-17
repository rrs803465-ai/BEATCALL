package com.lunyx.beatcall;

import android.telecom.Call;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Live list of calls plus change listeners. All callbacks arrive on the main thread. */
final class CallHolder {
    interface Listener { void onChanged(); }

    private static final List<Call> CALLS = new CopyOnWriteArrayList<>();
    private static final List<Listener> LISTENERS = new CopyOnWriteArrayList<>();

    private CallHolder() { }

    static void add(Call c) { CALLS.add(c); fire(); }
    static void remove(Call c) { CALLS.remove(c); fire(); }
    static void addListener(Listener l) { if (!LISTENERS.contains(l)) LISTENERS.add(l); }
    static void removeListener(Listener l) { LISTENERS.remove(l); }

    static void fire() {
        for (Listener l : LISTENERS) l.onChanged();
    }

    static Call ringing() {
        for (Call c : CALLS) if (c.getState() == Call.STATE_RINGING) return c;
        return null;
    }

    /**
     * The call the in-call screen should show: active first, then anything not ringing.
     * A call that was just answered is still RINGING for a moment, so it is the last fallback
     * (returning null there is what used to close the in-call screen right after answering).
     */
    static Call current() {
        for (Call c : CALLS) if (c.getState() == Call.STATE_ACTIVE) return c;
        for (Call c : CALLS) if (c.getState() != Call.STATE_RINGING && c.getState() != Call.STATE_DISCONNECTED) return c;
        for (Call c : CALLS) if (c.getState() == Call.STATE_RINGING) return c;
        return null;
    }

    static boolean isEmpty() { return CALLS.isEmpty(); }
}
