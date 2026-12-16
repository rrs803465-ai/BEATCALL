package com.lunyx.beatcall;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** Declared only because Android's default-dialer check expects it. Quick-reply SMS is not implemented. */
public class RespondViaMessageService extends Service {
    @Override
    public IBinder onBind(Intent intent) { return null; }
}
