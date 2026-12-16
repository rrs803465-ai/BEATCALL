package com.lunyx.beatcall;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.provider.ContactsContract;
import android.telecom.Call;
import android.telephony.PhoneNumberUtils;

import java.io.InputStream;
import java.util.Locale;

/** Resolves a phone number to the name and photo stored in the system contacts. */
final class ContactLookup {
    static final class Info {
        String name;
        Bitmap photo;
    }

    private ContactLookup() { }

    static String number(Call call) {
        if (call == null || call.getDetails() == null) return "";
        Uri h = call.getDetails().getHandle();
        return h == null ? "" : h.getSchemeSpecificPart();
    }

    static String pretty(String number) {
        if (number == null || number.isEmpty()) return "Unknown";
        String f = PhoneNumberUtils.formatNumber(number, Locale.getDefault().getCountry());
        return f != null ? f : number;
    }

    /** Blocking. Call off the UI thread. Fields stay null when nothing is found. */
    static Info lookup(Context c, String number) {
        Info info = new Info();
        if (number == null || number.isEmpty()) return info;
        try {
            Uri u = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(number));
            try (Cursor cur = c.getContentResolver().query(u,
                    new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup.PHOTO_URI},
                    null, null, null)) {
                if (cur != null && cur.moveToFirst()) {
                    info.name = cur.getString(0);
                    String photo = cur.getString(1);
                    if (photo != null) {
                        try (InputStream in = c.getContentResolver().openInputStream(Uri.parse(photo))) {
                            if (in != null) info.photo = BitmapFactory.decodeStream(in);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // no permission or provider hiccup: fall back to the bare number
        }
        return info;
    }
}
