package com.lunyx.beatcall;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telecom.Call;
import android.telecom.VideoProfile;

/** Answer / Decline buttons on the heads-up notification. */
public class CallActionReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        Call c = CallHolder.ringing();
        if (c == null) return;
        if (CallService.ACT_ANSWER.equals(intent.getAction())) {
            c.answer(VideoProfile.STATE_AUDIO_ONLY);
        } else {
            c.reject(false, null);
        }
    }
}
