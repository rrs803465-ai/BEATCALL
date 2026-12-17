package com.lunyx.beatcall;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telecom.Call;
import android.telecom.VideoProfile;

/** Answer / Decline / End buttons on the call notifications. */
public class CallActionReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String a = intent.getAction();
        if (CallService.ACT_HANGUP.equals(a)) {
            Call c = CallHolder.current();
            if (c != null) c.disconnect();
            return;
        }
        Call c = CallHolder.ringing();
        if (c == null) return;
        if (CallService.ACT_ANSWER.equals(a)) c.answer(VideoProfile.STATE_AUDIO_ONLY);
        else c.reject(false, null);
    }
}
