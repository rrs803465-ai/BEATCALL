package com.lunyx.beatcall;

import android.Manifest;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.telecom.TelecomManager;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Recents, Contacts, Keypad and Settings in one activity. Also the default-dialer entry point. */
public class MainActivity extends Activity {
    private static final int REQ_PERMS = 1, REQ_ROLE = 2, REQ_VIDEO = 3, REQ_SONG = 4;
    private static boolean roleAsked;

    interface Page {
        View view();
        void refresh();
    }

    private final Page[] pages = new Page[4];
    private final TextView[] tabs = new TextView[4];
    private FrameLayout content;
    private int current = 2;
    private Prefs prefs;
    private KeypadPage keypad;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = new Prefs(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        root.setFitsSystemWindows(true);

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout bar = new LinearLayout(this);
        bar.setBackgroundColor(Ui.SURFACE);
        String[] names = {"Recents", "Contacts", "Keypad", "Settings"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView t = Ui.text(this, names[i], 13, Ui.MUTED, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 16));
            t.setOnClickListener(v -> select(idx));
            tabs[i] = t;
            bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        root.addView(bar, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);

        pages[0] = new RecentsPage();
        pages[1] = new ContactsPage();
        keypad = new KeypadPage();
        pages[2] = keypad;
        pages[3] = new SettingsPage();

        handleIntent(getIntent());
        select(current);
        askPermissions();
        AudioEngine.get().warmUp(this);
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        setIntent(i);
        handleIntent(i);
        select(current);
    }

    private void handleIntent(Intent i) {
        Uri d = i == null ? null : i.getData();
        if (d != null && "tel".equals(d.getScheme())) {
            keypad.setNumber(d.getSchemeSpecificPart());
            current = 2;
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        pages[current].refresh();
        maybeAskRole();
    }

    private void select(int i) {
        current = i;
        content.removeAllViews();
        content.addView(pages[i].view(), new FrameLayout.LayoutParams(-1, -1));
        for (int k = 0; k < 4; k++) tabs[k].setTextColor(k == i ? Ui.ACCENT : Ui.MUTED);
        pages[i].refresh();
    }

    // ------------------------------------------------------------------ permissions / role

    private boolean has(String perm) {
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    private void askPermissions() {
        List<String> need = new ArrayList<>();
        for (String p : new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG,
                Manifest.permission.CALL_PHONE}) {
            if (!has(p)) need.add(p);
        }
        if (Build.VERSION.SDK_INT >= 33 && !has("android.permission.POST_NOTIFICATIONS")) {
            need.add("android.permission.POST_NOTIFICATIONS");
        }
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        for (Page p : pages) if (p != null) p.refresh();
    }

    private boolean isDefaultDialer() {
        RoleManager rm = (RoleManager) getSystemService(Context.ROLE_SERVICE);
        return rm != null && rm.isRoleHeld(RoleManager.ROLE_DIALER);
    }

    void askRole() {
        RoleManager rm = (RoleManager) getSystemService(Context.ROLE_SERVICE);
        if (rm == null || !rm.isRoleAvailable(RoleManager.ROLE_DIALER)) {
            Toast.makeText(this, "This device has no default phone app setting", Toast.LENGTH_LONG).show();
            return;
        }
        if (rm.isRoleHeld(RoleManager.ROLE_DIALER)) {
            Toast.makeText(this, "Already the default phone app", Toast.LENGTH_SHORT).show();
            return;
        }
        startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER), REQ_ROLE);
    }

    private void maybeAskRole() {
        if (roleAsked) return;
        roleAsked = true;
        if (!isDefaultDialer()) askRole();
    }

    void place(String number) {
        if (number == null || number.trim().isEmpty()) return;
        if (!has(Manifest.permission.CALL_PHONE)) {
            askPermissions();
            return;
        }
        TelecomManager tm = (TelecomManager) getSystemService(Context.TELECOM_SERVICE);
        try {
            tm.placeCall(Uri.fromParts("tel", number.trim(), null), new Bundle());
        } catch (SecurityException e) {
            Toast.makeText(this, "Call permission missing", Toast.LENGTH_SHORT).show();
        }
    }

    void pick(String mime, int code) {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(mime);
        startActivityForResult(i, code);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_ROLE) {
            for (Page p : pages) if (p != null) p.refresh();
            return;
        }
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        final boolean video = req == REQ_VIDEO;
        if (!video && req != REQ_SONG) return;
        Toast.makeText(this, "Importing…", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            String msg;
            try {
                String name = Prefs.importUri(getApplicationContext(), uri,
                        video ? prefs.videoTarget() : prefs.songTarget());
                if (video) prefs.setVideoName(name); else { prefs.setSongName(name); AudioEngine.get().warmUp(this); }
                msg = "Saved " + name;
            } catch (Exception e) {
                msg = "Import failed: " + e.getMessage();
            }
            final String m = msg;
            runOnUiThread(() -> {
                Toast.makeText(this, m, Toast.LENGTH_SHORT).show();
                pages[3].refresh();
            });
        }, "beatcall-import").start();
    }

    // ------------------------------------------------------------------ list rows

    private View row(String title, String sub, String right, int rightColor) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int p = Ui.dp(this, 14);
        r.setPadding(p, Ui.dp(this, 10), p, Ui.dp(this, 10));
        TextView av = Ui.text(this, Ui.initial(title), 18, Color.WHITE, true);
        av.setGravity(Gravity.CENTER);
        av.setBackground(Ui.oval(Ui.ACCENT));
        r.addView(av, new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = Ui.text(this, title, 16, Ui.TEXT, true);
        t.setSingleLine(true);
        TextView s = Ui.text(this, sub, 13, Ui.MUTED, false);
        s.setSingleLine(true);
        col.addView(t);
        col.addView(s);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -2, 1f);
        cl.leftMargin = Ui.dp(this, 14);
        r.addView(col, cl);
        if (right != null) r.addView(Ui.text(this, right, 18, rightColor, true));
        return r;
    }

    // ------------------------------------------------------------------ Contacts

    private final class ContactsPage implements Page {
        final class Entry { String name, number; }
        final LinearLayout root = new LinearLayout(MainActivity.this);
        final EditText search = new EditText(MainActivity.this);
        final TextView empty = Ui.text(MainActivity.this, "", 14, Ui.MUTED, false);
        final ListView list = new ListView(MainActivity.this);
        final List<Entry> all = new ArrayList<>();
        final List<Entry> shown = new ArrayList<>();
        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View v, ViewGroup p) {
                Entry e = shown.get(i);
                return row(e.name, e.number, "Call", Ui.GREEN);
            }
        };

        ContactsPage() {
            root.setOrientation(LinearLayout.VERTICAL);
            search.setHint("Search contacts");
            search.setHintTextColor(Ui.MUTED);
            search.setTextColor(Ui.TEXT);
            search.setSingleLine(true);
            search.setBackground(Ui.rounded(Ui.SURFACE, Ui.dp(MainActivity.this, 12)));
            int p = Ui.dp(MainActivity.this, 14);
            search.setPadding(p, p, p, p);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
            sl.setMargins(p, p, p, 0);
            root.addView(search, sl);
            empty.setPadding(p, p, p, p);
            root.addView(empty);
            list.setDivider(null);
            list.setAdapter(adapter);
            list.setOnItemClickListener((a, v, i, id) -> place(shown.get(i).number));
            root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { filter(); }
                @Override public void afterTextChanged(Editable s) { }
            });
        }

        @Override public View view() { return root; }

        @Override public void refresh() {
            if (!has(Manifest.permission.READ_CONTACTS)) {
                empty.setText("Allow the contacts permission to see your contacts.");
                empty.setOnClickListener(v -> askPermissions());
                return;
            }
            new Thread(() -> {
                List<Entry> out = new ArrayList<>();
                Set<String> seen = new HashSet<>();
                try (Cursor c = getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        new String[]{ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                                ContactsContract.CommonDataKinds.Phone.NUMBER},
                        null, null, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " COLLATE NOCASE ASC")) {
                    while (c != null && c.moveToNext()) {
                        Entry e = new Entry();
                        e.name = c.getString(0) == null ? "" : c.getString(0);
                        e.number = c.getString(1) == null ? "" : c.getString(1);
                        String key = e.name.toLowerCase(Locale.ROOT) + "|" + e.number.replaceAll("[^0-9+]", "");
                        if (!e.number.isEmpty() && seen.add(key)) out.add(e);
                    }
                } catch (Exception ignored) { }
                runOnUiThread(() -> {
                    all.clear();
                    all.addAll(out);
                    empty.setText(out.isEmpty() ? "No contacts found." : out.size() + " contacts");
                    empty.setOnClickListener(null);
                    filter();
                });
            }, "beatcall-contacts").start();
        }

        void filter() {
            String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            String qd = q.replaceAll("[^0-9+]", "");
            shown.clear();
            for (Entry e : all) {
                if (q.isEmpty() || e.name.toLowerCase(Locale.ROOT).contains(q)
                        || (!qd.isEmpty() && e.number.replaceAll("[^0-9+]", "").contains(qd))) {
                    shown.add(e);
                }
            }
            adapter.notifyDataSetChanged();
        }
    }

    // ------------------------------------------------------------------ Recents

    private final class RecentsPage implements Page {
        final class Entry { String number, name; int type; long date; }
        final LinearLayout root = new LinearLayout(MainActivity.this);
        final TextView empty = Ui.text(MainActivity.this, "", 14, Ui.MUTED, false);
        final ListView list = new ListView(MainActivity.this);
        final List<Entry> items = new ArrayList<>();
        final DateFormat df = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT);
        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int i) { return items.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View v, ViewGroup p) {
                Entry e = items.get(i);
                String title = e.name != null && !e.name.isEmpty() ? e.name : ContactLookup.pretty(e.number);
                String glyph;
                int col = Ui.MUTED;
                switch (e.type) {
                    case CallLog.Calls.OUTGOING_TYPE: glyph = "↗"; break;
                    case CallLog.Calls.MISSED_TYPE: glyph = "✕"; col = Ui.RED; break;
                    case CallLog.Calls.REJECTED_TYPE: glyph = "✕"; break;
                    default: glyph = "↙";
                }
                return row(title, df.format(new Date(e.date)), glyph, col);
            }
        };

        RecentsPage() {
            root.setOrientation(LinearLayout.VERTICAL);
            int p = Ui.dp(MainActivity.this, 14);
            empty.setPadding(p, p, p, p);
            root.addView(empty);
            list.setDivider(null);
            list.setAdapter(adapter);
            list.setOnItemClickListener((a, v, i, id) -> place(items.get(i).number));
            root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        }

        @Override public View view() { return root; }

        @Override public void refresh() {
            if (!has(Manifest.permission.READ_CALL_LOG)) {
                empty.setText("Allow the call log permission to see recent calls.");
                empty.setOnClickListener(v -> askPermissions());
                return;
            }
            new Thread(() -> {
                List<Entry> out = new ArrayList<>();
                try (Cursor c = getContentResolver().query(CallLog.Calls.CONTENT_URI,
                        new String[]{CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE},
                        null, null, CallLog.Calls.DATE + " DESC")) {
                    while (c != null && c.moveToNext() && out.size() < 300) {
                        Entry e = new Entry();
                        e.number = c.getString(0) == null ? "" : c.getString(0);
                        e.name = c.getString(1);
                        e.type = c.getInt(2);
                        e.date = c.getLong(3);
                        out.add(e);
                    }
                } catch (Exception ignored) { }
                runOnUiThread(() -> {
                    items.clear();
                    items.addAll(out);
                    empty.setText(out.isEmpty() ? "No recent calls." : "");
                    empty.setVisibility(out.isEmpty() ? View.VISIBLE : View.GONE);
                    empty.setOnClickListener(null);
                    adapter.notifyDataSetChanged();
                });
            }, "beatcall-recents").start();
        }
    }

    // ------------------------------------------------------------------ Keypad

    private final class KeypadPage implements Page {
        final LinearLayout root = new LinearLayout(MainActivity.this);
        final TextView number = Ui.text(MainActivity.this, "", 32, Ui.TEXT, false);
        final StringBuilder digits = new StringBuilder();

        KeypadPage() {
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER_HORIZONTAL);
            number.setGravity(Gravity.CENTER);
            number.setSingleLine(true);
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, Ui.dp(MainActivity.this, 90));
            root.addView(number, nl);
            root.addView(new Keypad(MainActivity.this, new Keypad.Callback() {
                @Override public void down(char k) { digits.append(k); show(); }
                @Override public void up(char k) { }
            }));

            LinearLayout actions = new LinearLayout(MainActivity.this);
            actions.setGravity(Gravity.CENTER);
            TextView call = Ui.button(MainActivity.this, "Call", Ui.GREEN);
            call.setTextSize(17);
            call.setOnClickListener(v -> place(digits.toString()));
            TextView back = Ui.button(MainActivity.this, "⌫", Ui.SURFACE);
            back.setTextSize(17);
            back.setOnClickListener(v -> { if (digits.length() > 0) digits.setLength(digits.length() - 1); show(); });
            back.setOnLongClickListener(v -> { digits.setLength(0); show(); return true; });
            int w = Ui.dp(MainActivity.this, 130), m = Ui.dp(MainActivity.this, 10);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(w, -2);
            cl.setMargins(m, m, m, m);
            actions.addView(call, cl);
            actions.addView(back, new LinearLayout.LayoutParams(Ui.dp(MainActivity.this, 70), -2));
            root.addView(actions);
        }

        void setNumber(String n) { digits.setLength(0); digits.append(n == null ? "" : n); show(); }
        void show() { number.setText(digits.toString()); }

        @Override public View view() { return root; }
        @Override public void refresh() { show(); }
    }

    // ------------------------------------------------------------------ Settings

    private final class SettingsPage implements Page {
        final ScrollView scroll = new ScrollView(MainActivity.this);
        final LinearLayout col = new LinearLayout(MainActivity.this);
        TextView roleStatus, videoStatus, songStatus, syncLabel, sensLabel;
        SeekBar sync, sens;

        SettingsPage() {
            col.setOrientation(LinearLayout.VERTICAL);
            int p = Ui.dp(MainActivity.this, 16);
            col.setPadding(p, p, p, p);
            scroll.addView(col);

            col.addView(title("Default phone app"));
            roleStatus = Ui.text(MainActivity.this, "", 14, Ui.MUTED, false);
            col.addView(roleStatus);
            col.addView(action("Set as default phone app", Ui.ACCENT, v -> askRole()));

            col.addView(title("Wallpaper video (mp4)"));
            videoStatus = Ui.text(MainActivity.this, "", 14, Ui.MUTED, false);
            col.addView(videoStatus);
            LinearLayout vr = new LinearLayout(MainActivity.this);
            vr.addView(action("Choose mp4", Ui.ACCENT, v -> pick("video/*", REQ_VIDEO)), weight());
            vr.addView(action("Remove", Ui.SURFACE, v -> { prefs.clearVideo(); refresh(); }), weight());
            col.addView(vr);

            col.addView(title("Ring song"));
            songStatus = Ui.text(MainActivity.this, "", 14, Ui.MUTED, false);
            col.addView(songStatus);
            LinearLayout sr = new LinearLayout(MainActivity.this);
            sr.addView(action("Choose song", Ui.ACCENT, v -> pick("audio/*", REQ_SONG)), weight());
            sr.addView(action("Remove", Ui.SURFACE, v -> { prefs.clearSong(); refresh(); }), weight());
            col.addView(sr);

            col.addView(title("Beat sync offset"));
            syncLabel = Ui.text(MainActivity.this, "", 14, Ui.MUTED, false);
            col.addView(syncLabel);
            sync = new SeekBar(MainActivity.this);
            sync.setMax(600);
            sync.setProgress(prefs.syncOffsetMs() + 300);
            sync.setOnSeekBarChangeListener(new Seek() {
                @Override void changed(int v) { prefs.setSyncOffsetMs(v - 300); label(); }
            });
            col.addView(sync);
            col.addView(Ui.text(MainActivity.this, "Visuals late: raise it. Visuals early: lower it. Bluetooth usually needs a raise.", 12, Ui.MUTED, false));

            col.addView(title("Beat sensitivity"));
            sensLabel = Ui.text(MainActivity.this, "", 14, Ui.MUTED, false);
            col.addView(sensLabel);
            sens = new SeekBar(MainActivity.this);
            sens.setMax(100);
            sens.setProgress(Math.round((prefs.sensitivity() - 0.5f) * 50f));
            sens.setOnSeekBarChangeListener(new Seek() {
                @Override void changed(int v) { prefs.setSensitivity(0.5f + v / 50f); label(); }
            });
            col.addView(sens);

            col.addView(title("Test"));
            col.addView(action("Preview the call screen", Ui.GREEN, v ->
                    startActivity(new Intent(MainActivity.this, IncomingCallActivity.class)
                            .putExtra(IncomingCallActivity.EXTRA_PREVIEW, true))));
            col.addView(Ui.text(MainActivity.this,
                    "Contacts and recents are read from the phone's shared contact store, so everything your old phone app showed is already here.",
                    12, Ui.MUTED, false));
        }

        abstract class Seek implements SeekBar.OnSeekBarChangeListener {
            abstract void changed(int v);
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) { if (user) changed(v); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { AudioEngine.get().warmUp(MainActivity.this); }
        }

        LinearLayout.LayoutParams weight() {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.setMargins(0, 0, Ui.dp(MainActivity.this, 8), 0);
            return lp;
        }

        TextView title(String s) {
            TextView t = Ui.text(MainActivity.this, s, 16, Ui.TEXT, true);
            t.setPadding(0, Ui.dp(MainActivity.this, 22), 0, Ui.dp(MainActivity.this, 6));
            return t;
        }

        TextView action(String s, int color, View.OnClickListener l) {
            TextView b = Ui.button(MainActivity.this, s, color);
            b.setOnClickListener(l);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Ui.dp(MainActivity.this, 8);
            b.setLayoutParams(lp);
            return b;
        }

        void label() {
            int ms = prefs.syncOffsetMs();
            syncLabel.setText((ms >= 0 ? "+" : "") + ms + " ms");
            sensLabel.setText(String.format(Locale.US, "%.2f", prefs.sensitivity()));
        }

        @Override public View view() { return scroll; }

        @Override public void refresh() {
            roleStatus.setText(isDefaultDialer() ? "Active. BeatCall handles your calls." : "Not set. Calls still use your old phone app.");
            String v = prefs.videoName(), s = prefs.songName();
            videoStatus.setText(v != null ? v : "None. A gradient is used.");
            songStatus.setText(s != null ? s : "None. Your system ringtone is analysed instead.");
            label();
        }
    }
}
