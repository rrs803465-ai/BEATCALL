package com.lunyx.beatcall;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.InCallService;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Telecom entry point. Owns the ringing lifecycle (sound, screen wake, notification) and keeps a
 * notification up for the whole call so the call screen can always be reopened.
 */
public class CallService extends InCallService {
    static final String ACT_ANSWER = "com.lunyx.beatcall.ANSWER";
    static final String ACT_DECLINE = "com.lunyx.beatcall.DECLINE";
    static final String ACT_HANGUP = "com.lunyx.beatcall.HANGUP";
    private static final String CH_INCOMING = "incoming_calls";
    private static final String CH_ONGOING = "ongoing_calls";
    private static final int NOTIF_ID = 1001;

    private static CallService instance;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<String, String> names = new HashMap<>();
    private final Set<String> lookups = new HashSet<>();
    private Call ringingShown;
    private PowerManager.WakeLock wake;

    static CallService get() { return instance; }

    private final Call.Callback callback = new Call.Callback() {
        @Override public void onStateChanged(Call call, int state) { handle(call); }
        @Override public void onDetailsChanged(Call call, Call.Details details) {
            refreshNotification();
            CallHolder.fire();
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        NotificationManager nm = nm();
        NotificationChannel in = new NotificationChannel(CH_INCOMING, "Incoming calls", NotificationManager.IMPORTANCE_HIGH);
        in.setSound(null, null);            // the app plays the ring song itself
        in.enableVibration(false);
        in.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(in);
        NotificationChannel on = new NotificationChannel(CH_ONGOING, "Ongoing calls", NotificationManager.IMPORTANCE_LOW);
        on.setSound(null, null);
        on.enableVibration(false);
        on.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        nm.createNotificationChannel(on);
        AudioEngine.get().warmUp(this);
    }

    @Override
    public void onDestroy() {
        instance = null;
        stopRinging();
        nm().cancel(NOTIF_ID);
        super.onDestroy();
    }

    @Override
    public void onCallAdded(Call call) {
        super.onCallAdded(call);
        call.registerCallback(callback);
        CallHolder.add(call);
        handle(call);
    }

    @Override
    public void onCallRemoved(Call call) {
        super.onCallRemoved(call);
        call.unregisterCallback(callback);
        CallHolder.remove(call);
        if (CallHolder.ringing() == null) stopRinging();
        refreshNotification();
    }

    @Override
    public void onCallAudioStateChanged(CallAudioState state) {
        CallHolder.fire();
    }

    private NotificationManager nm() {
        return (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
    }

    private void handle(Call call) {
        int s = call.getState();
        if (s == Call.STATE_RINGING) {
            showIncoming(call);
        } else {
            if (CallHolder.ringing() == null) stopRinging();
            if (s == Call.STATE_ACTIVE || s == Call.STATE_DIALING || s == Call.STATE_CONNECTING) {
                launch(InCallActivity.class);
            }
            refreshNotification();
        }
        CallHolder.fire();
    }

    // ------------------------------------------------------------------ ringing

    private void showIncoming(Call call) {
        if (ringingShown == call) return;
        ringingShown = call;
        wakeScreen();
        AudioEngine.get().start(this, false);
        postIncoming(call);
        launch(IncomingCallActivity.class);
    }

    private void postIncoming(Call call) {
        String number = ContactLookup.number(call);
        String title = titleFor(number);
        resolveName(number);

        Intent full = new Intent(this, IncomingCallActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION);
        PendingIntent fullPi = PendingIntent.getActivity(this, 0, full,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent answer = broadcast(1, ACT_ANSWER);
        PendingIntent decline = broadcast(2, ACT_DECLINE);

        Notification.Builder b = new Notification.Builder(this, CH_INCOMING)
                .setSmallIcon(android.R.drawable.sym_action_call)
                .setCategory(Notification.CATEGORY_CALL)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setFullScreenIntent(fullPi, true)
                .setContentIntent(fullPi);
        if (Build.VERSION.SDK_INT >= 31) {
            Person p = new Person.Builder().setName(title).setImportant(true).build();
            b.setStyle(Notification.CallStyle.forIncomingCall(p, decline, answer));
        } else {
            b.setContentTitle(title).setContentText("Incoming call")
                    .addAction(new Notification.Action.Builder(
                            Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "Decline", decline).build())
                    .addAction(new Notification.Action.Builder(
                            Icon.createWithResource(this, android.R.drawable.sym_action_call), "Answer", answer).build());
        }
        notifySafe(b.build());
    }

    @SuppressWarnings("deprecation")
    private void wakeScreen() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            releaseWake();
            wake = pm.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK | PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "beatcall:ring");
            wake.acquire(20_000);
        } catch (Exception ignored) { }
    }

    private void releaseWake() {
        if (wake != null && wake.isHeld()) {
            try { wake.release(); } catch (Exception ignored) { }
        }
        wake = null;
    }

    private void stopRinging() {
        ringingShown = null;
        AudioEngine.get().stop();
        releaseWake();
    }

    // ------------------------------------------------------------------ ongoing call notification

    /** Keeps exactly one call notification in sync with the call list. */
    private void refreshNotification() {
        if (CallHolder.ringing() != null) return;      // the incoming notification owns the slot
        Call c = CallHolder.current();
        if (c == null || c.getState() == Call.STATE_DISCONNECTED) {
            nm().cancel(NOTIF_ID);
            return;
        }
        String number = ContactLookup.number(c);
        String title = titleFor(number);
        resolveName(number);

        Intent open = new Intent(this, InCallActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent openPi = PendingIntent.getActivity(this, 3, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent hang = broadcast(4, ACT_HANGUP);

        String status;
        switch (c.getState()) {
            case Call.STATE_DIALING:
            case Call.STATE_CONNECTING: status = "Calling…"; break;
            case Call.STATE_HOLDING: status = "On hold"; break;
            default: status = "Ongoing call";
        }
        Notification.Builder b = new Notification.Builder(this, CH_ONGOING)
                .setSmallIcon(android.R.drawable.sym_action_call)
                .setCategory(Notification.CATEGORY_CALL)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setOngoing(true)
                .setContentText(status)
                .setContentIntent(openPi);
        long connected = c.getDetails().getConnectTimeMillis();
        if (connected > 0 && c.getState() == Call.STATE_ACTIVE) {
            b.setWhen(connected).setShowWhen(true).setUsesChronometer(true);
        }
        if (Build.VERSION.SDK_INT >= 31) {
            Person p = new Person.Builder().setName(title).setImportant(true).build();
            b.setStyle(Notification.CallStyle.forOngoingCall(p, hang));
        } else {
            b.setContentTitle(title).addAction(new Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "End call", hang).build());
        }
        notifySafe(b.build());
    }

    // ------------------------------------------------------------------ helpers

    private PendingIntent broadcast(int code, String action) {
        return PendingIntent.getBroadcast(this, code,
                new Intent(this, CallActionReceiver.class).setAction(action),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private String titleFor(String number) {
        String n = names.get(number);
        return n != null ? n : ContactLookup.pretty(number);
    }

    /** Looks the contact name up once per number, then re-posts whichever notification is showing. */
    private void resolveName(final String number) {
        if (number == null || number.isEmpty() || names.containsKey(number) || !lookups.add(number)) return;
        new Thread(() -> {
            ContactLookup.Info info = ContactLookup.lookup(getApplicationContext(), number);
            if (info.name == null) return;
            main.post(() -> {
                names.put(number, info.name);
                Call r = CallHolder.ringing();
                if (r != null) postIncoming(r); else refreshNotification();
            });
        }, "beatcall-name").start();
    }

    private void notifySafe(Notification n) {
        try {
            nm().notify(NOTIF_ID, n);
        } catch (SecurityException ignored) {
            // notification permission denied: screens still open directly
        }
    }

    private void launch(Class<?> cls) {
        try {
            startActivity(new Intent(this, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } catch (Exception ignored) {
            // blocked background start: the notification is the fallback
        }
    }
}
