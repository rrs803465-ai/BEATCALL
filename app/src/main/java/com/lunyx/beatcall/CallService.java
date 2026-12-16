package com.lunyx.beatcall;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.graphics.drawable.Icon;
import android.telecom.Call;
import android.telecom.CallAudioState;
import android.telecom.InCallService;

/** Telecom entry point. Owns the ringing lifecycle: sound, notification, and which screen shows. */
public class CallService extends InCallService {
    static final String ACT_ANSWER = "com.lunyx.beatcall.ANSWER";
    static final String ACT_DECLINE = "com.lunyx.beatcall.DECLINE";
    private static final String CHANNEL = "incoming_calls";
    private static final int NOTIF_ID = 1001;

    private static CallService instance;
    private Call ringingShown;

    static CallService get() { return instance; }

    private final Call.Callback callback = new Call.Callback() {
        @Override public void onStateChanged(Call call, int state) { handle(call); }
        @Override public void onDetailsChanged(Call call, Call.Details details) { CallHolder.fire(); }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        instance = this;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "Incoming calls", NotificationManager.IMPORTANCE_HIGH);
        ch.setSound(null, null);          // the app plays the ring song itself
        ch.enableVibration(false);
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).createNotificationChannel(ch);
        AudioEngine.get().warmUp(this);
    }

    @Override
    public void onDestroy() {
        instance = null;
        stopRinging();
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
    }

    @Override
    public void onCallAudioStateChanged(CallAudioState state) {
        CallHolder.fire();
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
        }
        CallHolder.fire();
    }

    private void showIncoming(Call call) {
        if (ringingShown == call) return;
        ringingShown = call;
        AudioEngine.get().start(this, false);

        String number = ContactLookup.number(call);
        String title = ContactLookup.pretty(number);

        Intent full = new Intent(this, IncomingCallActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_USER_ACTION);
        PendingIntent fullPi = PendingIntent.getActivity(this, 0, full,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent answer = PendingIntent.getBroadcast(this, 1,
                new Intent(this, CallActionReceiver.class).setAction(ACT_ANSWER),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        PendingIntent decline = PendingIntent.getBroadcast(this, 2,
                new Intent(this, CallActionReceiver.class).setAction(ACT_DECLINE),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification n = new Notification.Builder(this, CHANNEL)
                .setSmallIcon(android.R.drawable.sym_action_call)
                .setContentTitle(title)
                .setContentText("Incoming call")
                .setCategory(Notification.CATEGORY_CALL)
                .setOngoing(true)
                .setFullScreenIntent(fullPi, true)
                .setContentIntent(fullPi)
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel), "Decline", decline).build())
                .addAction(new Notification.Action.Builder(
                        Icon.createWithResource(this, android.R.drawable.sym_action_call), "Answer", answer).build())
                .build();
        try {
            ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).notify(NOTIF_ID, n);
        } catch (SecurityException ignored) {
            // notification permission denied: the direct launch below still covers an unlocked phone
        }
        launch(IncomingCallActivity.class);
    }

    private void stopRinging() {
        ringingShown = null;
        AudioEngine.get().stop();
        ((NotificationManager) getSystemService(NOTIFICATION_SERVICE)).cancel(NOTIF_ID);
    }

    private void launch(Class<?> cls) {
        try {
            startActivity(new Intent(this, cls).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP));
        } catch (Exception ignored) {
            // blocked background start: the full-screen notification is the fallback
        }
    }
}
