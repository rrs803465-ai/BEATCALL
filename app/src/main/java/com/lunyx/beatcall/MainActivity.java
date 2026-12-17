package com.lunyx.beatcall;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.app.role.RoleManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.CallLog;
import android.provider.ContactsContract;
import android.provider.Settings;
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
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Recents, Contacts, Keypad and Settings. Also the default-dialer entry point. */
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
    private TextView callBar;
    private int current = 2;
    private Prefs prefs;
    private KeypadPage keypad;

    private final CallHolder.Listener callListener = this::updateCallBar;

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

        // "Return to call" strip, shown whenever a call exists
        callBar = Ui.text(this, "Call in progress · tap to return", 14, Color.WHITE, true);
        callBar.setGravity(Gravity.CENTER);
        callBar.setBackground(Ui.gradient(0xFF1FB86B, 0xFF14A0C4, Ui.dp(this, 16)));
        callBar.setPadding(0, Ui.dp(this, 13), 0, Ui.dp(this, 13));
        callBar.setVisibility(View.GONE);
        callBar.setOnClickListener(v -> startActivity(new Intent(this, InCallActivity.class)));
        LinearLayout.LayoutParams cbl = new LinearLayout.LayoutParams(-1, -2);
        cbl.setMargins(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 16), 0);
        root.addView(callBar, cbl);

        content = new FrameLayout(this);
        root.addView(content, new LinearLayout.LayoutParams(-1, 0, 1f));

        LinearLayout nav = new LinearLayout(this);
        nav.setBackground(Ui.rounded(Ui.SURFACE2, Ui.dp(this, 30)));
        int np = Ui.dp(this, 6);
        nav.setPadding(np, np, np, np);
        String[] names = {"Recents", "Contacts", "Keypad", "Settings"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView t = Ui.text(this, names[i], 13, Ui.MUTED, true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(this, 13), 0, Ui.dp(this, 13));
            t.setOnClickListener(v -> select(idx));
            tabs[i] = t;
            nav.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(-1, -2);
        nl.setMargins(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 16), Ui.dp(this, 14));
        root.addView(nav, nl);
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
    protected void onStart() {
        super.onStart();
        CallHolder.addListener(callListener);
        updateCallBar();
    }

    @Override
    protected void onStop() {
        CallHolder.removeListener(callListener);
        super.onStop();
    }

    @Override
    protected void onResume() {
        super.onResume();
        pages[current].refresh();
        maybeAskRole();
    }

    private void updateCallBar() {
        callBar.setVisibility(CallHolder.current() != null ? View.VISIBLE : View.GONE);
    }

    private void select(int i) {
        current = i;
        content.removeAllViews();
        content.addView(pages[i].view(), new FrameLayout.LayoutParams(-1, -1));
        for (int k = 0; k < 4; k++) {
            boolean sel = k == i;
            tabs[k].setTextColor(sel ? Color.WHITE : Ui.MUTED);
            tabs[k].setBackground(sel ? Ui.gradient(0xFF7C5CFF, 0xFF3D8BFF, Ui.dp(this, 24)) : null);
        }
        pages[i].refresh();
    }

    // ------------------------------------------------------------------ permissions / role

    private boolean has(String perm) {
        return checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    private boolean notificationsOk() {
        return Build.VERSION.SDK_INT < 33 || has("android.permission.POST_NOTIFICATIONS");
    }

    private boolean fullScreenOk() {
        if (Build.VERSION.SDK_INT >= 34) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            return nm.canUseFullScreenIntent();
        }
        return true;
    }

    private void askPermissions() {
        List<String> need = new ArrayList<>();
        for (String p : new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.READ_CALL_LOG,
                Manifest.permission.CALL_PHONE}) {
            if (!has(p)) need.add(p);
        }
        if (!notificationsOk()) need.add("android.permission.POST_NOTIFICATIONS");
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

    // ------------------------------------------------------------------ shared pieces

    private LinearLayout header(String title, TextView sub) {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.VERTICAL);
        h.setPadding(Ui.dp(this, 22), Ui.dp(this, 22), Ui.dp(this, 22), Ui.dp(this, 10));
        h.addView(Ui.light(this, title, 34, Ui.TEXT));
        if (sub != null) {
            sub.setTextSize(13);
            sub.setTextColor(Ui.MUTED);
            h.addView(sub);
        }
        return h;
    }

    private View row(String avatarName, String title, int titleColor, String sub) {
        LinearLayout r = new LinearLayout(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(Ui.dp(this, 22), Ui.dp(this, 9), Ui.dp(this, 22), Ui.dp(this, 9));
        TextView av = Ui.text(this, Ui.initial(avatarName), 17, Color.WHITE, true);
        av.setGravity(Gravity.CENTER);
        av.setBackground(Ui.avatarBg(avatarName));
        r.addView(av, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = Ui.text(this, title, 16, titleColor, true);
        t.setSingleLine(true);
        TextView s = Ui.text(this, sub, 13, Ui.MUTED, false);
        s.setSingleLine(true);
        col.addView(t);
        col.addView(s);
        LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, -2, 1f);
        cl.leftMargin = Ui.dp(this, 16);
        r.addView(col, cl);
        return r;
    }

    private ListView styledList() {
        ListView l = new ListView(this);
        l.setDivider(null);
        l.setSelector(new ColorDrawable(0x14FFFFFF));
        l.setVerticalScrollBarEnabled(false);
        return l;
    }

    // ------------------------------------------------------------------ Contacts

    private final class ContactsPage implements Page {
        final class Entry { String name, number; }
        final LinearLayout root = new LinearLayout(MainActivity.this);
        final TextView sub = new TextView(MainActivity.this);
        final EditText search = new EditText(MainActivity.this);
        final ListView list = styledList();
        final List<Entry> all = new ArrayList<>();
        final List<Object> shown = new ArrayList<>();   // String = letter header, Entry = contact
        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return shown.size(); }
            @Override public Object getItem(int i) { return shown.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public int getViewTypeCount() { return 2; }
            @Override public int getItemViewType(int i) { return shown.get(i) instanceof String ? 0 : 1; }
            @Override public boolean areAllItemsEnabled() { return false; }
            @Override public boolean isEnabled(int i) { return shown.get(i) instanceof Entry; }
            @Override public View getView(int i, View v, ViewGroup p) {
                Object o = shown.get(i);
                if (o instanceof String) {
                    TextView t = Ui.text(MainActivity.this, (String) o, 12, Ui.ACCENT, true);
                    t.setLetterSpacing(0.12f);
                    t.setPadding(Ui.dp(MainActivity.this, 22), Ui.dp(MainActivity.this, 16), 0, Ui.dp(MainActivity.this, 4));
                    return t;
                }
                Entry e = (Entry) o;
                return row(e.name, e.name, Ui.TEXT, e.number);
            }
        };

        ContactsPage() {
            root.setOrientation(LinearLayout.VERTICAL);
            root.addView(header("Contacts", sub));
            search.setHint("Search");
            search.setHintTextColor(Ui.MUTED);
            search.setTextColor(Ui.TEXT);
            search.setSingleLine(true);
            search.setBackground(Ui.rounded(Ui.SURFACE, Ui.dp(MainActivity.this, 16)));
            int p = Ui.dp(MainActivity.this, 15);
            search.setPadding(p, p, p, p);
            LinearLayout.LayoutParams sl = new LinearLayout.LayoutParams(-1, -2);
            sl.setMargins(Ui.dp(MainActivity.this, 20), 0, Ui.dp(MainActivity.this, 20), Ui.dp(MainActivity.this, 6));
            root.addView(search, sl);
            list.setAdapter(adapter);
            list.setOnItemClickListener((a, v, i, id) -> {
                Object o = shown.get(i);
                if (o instanceof Entry) place(((Entry) o).number);
            });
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
                sub.setText("Tap here and allow contacts access");
                sub.setOnClickListener(v -> askPermissions());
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
                    sub.setText(out.isEmpty() ? "No contacts found" : out.size() + " contacts");
                    sub.setOnClickListener(null);
                    filter();
                });
            }, "beatcall-contacts").start();
        }

        void filter() {
            String q = search.getText().toString().trim().toLowerCase(Locale.ROOT);
            String qd = q.replaceAll("[^0-9+]", "");
            shown.clear();
            String last = null;
            for (Entry e : all) {
                boolean hit = q.isEmpty() || e.name.toLowerCase(Locale.ROOT).contains(q)
                        || (!qd.isEmpty() && e.number.replaceAll("[^0-9+]", "").contains(qd));
                if (!hit) continue;
                if (q.isEmpty()) {
                    String l = e.name.isEmpty() || !Character.isLetter(e.name.charAt(0)) ? "#"
                            : String.valueOf(Character.toUpperCase(e.name.charAt(0)));
                    if (!l.equals(last)) { shown.add(l); last = l; }
                }
                shown.add(e);
            }
            adapter.notifyDataSetChanged();
        }
    }

    // ------------------------------------------------------------------ Recents

    private final class RecentsPage implements Page {
        final class Entry { String number, name; int type; long date; }
        final LinearLayout root = new LinearLayout(MainActivity.this);
        final TextView sub = new TextView(MainActivity.this);
        final ListView list = styledList();
        final List<Entry> items = new ArrayList<>();
        final BaseAdapter adapter = new BaseAdapter() {
            @Override public int getCount() { return items.size(); }
            @Override public Object getItem(int i) { return items.get(i); }
            @Override public long getItemId(int i) { return i; }
            @Override public View getView(int i, View v, ViewGroup p) {
                Entry e = items.get(i);
                String title = e.name != null && !e.name.isEmpty() ? e.name : ContactLookup.pretty(e.number);
                String dir;
                switch (e.type) {
                    case CallLog.Calls.OUTGOING_TYPE: dir = "Outgoing"; break;
                    case CallLog.Calls.MISSED_TYPE: dir = "Missed"; break;
                    case CallLog.Calls.REJECTED_TYPE: dir = "Declined"; break;
                    case CallLog.Calls.INCOMING_TYPE: dir = "Incoming"; break;
                    default: dir = "Call";
                }
                int color = e.type == CallLog.Calls.MISSED_TYPE ? Ui.RED : Ui.TEXT;
                return row(title, title, color, dir + " · " + when(e.date));
            }
        };

        RecentsPage() {
            root.setOrientation(LinearLayout.VERTICAL);
            root.addView(header("Recents", sub));
            list.setAdapter(adapter);
            list.setOnItemClickListener((a, v, i, id) -> place(items.get(i).number));
            root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1f));
        }

        String when(long t) {
            Calendar c = Calendar.getInstance();
            c.setTimeInMillis(t);
            Calendar n = Calendar.getInstance();
            String time = DateFormat.getTimeInstance(DateFormat.SHORT).format(new Date(t));
            if (same(c, n)) return "Today, " + time;
            n.add(Calendar.DAY_OF_YEAR, -1);
            if (same(c, n)) return "Yesterday, " + time;
            return DateFormat.getDateInstance(DateFormat.MEDIUM).format(new Date(t)) + ", " + time;
        }

        boolean same(Calendar a, Calendar b) {
            return a.get(Calendar.YEAR) == b.get(Calendar.YEAR) && a.get(Calendar.DAY_OF_YEAR) == b.get(Calendar.DAY_OF_YEAR);
        }

        @Override public View view() { return root; }

        @Override public void refresh() {
            if (!has(Manifest.permission.READ_CALL_LOG)) {
                sub.setText("Tap here and allow call log access");
                sub.setOnClickListener(v -> askPermissions());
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
                    sub.setText(out.isEmpty() ? "No recent calls" : "Tap a call to ring back");
                    sub.setOnClickListener(null);
                    adapter.notifyDataSetChanged();
                });
            }, "beatcall-recents").start();
        }
    }

    // ------------------------------------------------------------------ Keypad

    private final class KeypadPage implements Page {
        final LinearLayout root = new LinearLayout(MainActivity.this);
        final TextView number = Ui.light(MainActivity.this, "", 36, Ui.TEXT);
        final StringBuilder digits = new StringBuilder();
        final TextView back;

        KeypadPage() {
            root.setOrientation(LinearLayout.VERTICAL);
            root.setGravity(Gravity.CENTER_HORIZONTAL);
            number.setGravity(Gravity.CENTER);
            number.setSingleLine(true);
            root.addView(number, new LinearLayout.LayoutParams(-1, Ui.dp(MainActivity.this, 96)));
            root.addView(new Keypad(MainActivity.this, new Keypad.Callback() {
                @Override public void down(char k) { digits.append(k); show(); }
                @Override public void up(char k) { }
            }));

            LinearLayout actions = new LinearLayout(MainActivity.this);
            actions.setGravity(Gravity.CENTER_VERTICAL);
            View spacer = new View(MainActivity.this);
            actions.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
            PulseButton call = new PulseButton(MainActivity.this, Ui.GREEN, -135f, 0.5f);
            call.setContentDescription("Call");
            call.setOnClickListener(v -> place(digits.toString()));
            actions.addView(call, new LinearLayout.LayoutParams(Ui.dp(MainActivity.this, 74), Ui.dp(MainActivity.this, 74)));
            back = Ui.text(MainActivity.this, "⌫", 22, Ui.MUTED, false);
            back.setGravity(Gravity.CENTER);
            back.setOnClickListener(v -> { if (digits.length() > 0) digits.setLength(digits.length() - 1); show(); });
            back.setOnLongClickListener(v -> { digits.setLength(0); show(); return true; });
            actions.addView(back, new LinearLayout.LayoutParams(0, Ui.dp(MainActivity.this, 74), 1f));
            LinearLayout.LayoutParams al = new LinearLayout.LayoutParams(-1, -2);
            al.topMargin = Ui.dp(MainActivity.this, 12);
            root.addView(actions, al);
        }

        void setNumber(String n) { digits.setLength(0); digits.append(n == null ? "" : n); show(); }

        void show() {
            int len = digits.length();
            number.setTextSize(len > 15 ? 22 : len > 11 ? 28 : 36);
            number.setText(digits.toString());
            back.setVisibility(len > 0 ? View.VISIBLE : View.INVISIBLE);
        }

        @Override public View view() { return root; }
        @Override public void refresh() { show(); }
    }

    // ------------------------------------------------------------------ Settings

    private final class SettingsPage implements Page {
        final ScrollView scroll = new ScrollView(MainActivity.this);
        final LinearLayout col = new LinearLayout(MainActivity.this);
        TextView roleStatus, wakeStatus, videoStatus, songStatus, syncLabel, sensLabel;
        TextView videoRemove, songRemove;

        SettingsPage() {
            col.setOrientation(LinearLayout.VERTICAL);
            col.addView(header("Settings", null));
            scroll.setVerticalScrollBarEnabled(false);
            scroll.addView(col);
            final Context c = MainActivity.this;

            LinearLayout phone = card("Phone app");
            roleStatus = value(phone);
            phone.addView(action("Set as default phone app", v -> askRole(), true));

            LinearLayout wake = card("Wake on call");
            wakeStatus = value(wake);
            wake.addView(action("Open call permissions", v -> openFullScreenSettings(), false));

            LinearLayout wall = card("Call wallpaper");
            videoStatus = value(wall);
            LinearLayout vr = new LinearLayout(c);
            vr.addView(action("Choose mp4", v -> pick("video/*", REQ_VIDEO), true), weight(true));
            videoRemove = action("Remove", v -> { prefs.clearVideo(); refresh(); }, false);
            vr.addView(videoRemove, weight(false));
            wall.addView(vr);

            LinearLayout song = card("Ring song");
            songStatus = value(song);
            LinearLayout sr = new LinearLayout(c);
            sr.addView(action("Choose song", v -> pick("audio/*", REQ_SONG), true), weight(true));
            songRemove = action("Remove", v -> { prefs.clearSong(); refresh(); }, false);
            sr.addView(songRemove, weight(false));
            song.addView(sr);

            LinearLayout sync = card("Beat sync");
            syncLabel = value(sync);
            SeekBar sb = seek(600, prefs.syncOffsetMs() + 300);
            sb.setOnSeekBarChangeListener(new Seek() {
                @Override void changed(int v) { prefs.setSyncOffsetMs(v - 300); label(); }
            });
            sync.addView(sb);
            sync.addView(Ui.text(c, "Visuals late: raise it. Visuals early: lower it. Bluetooth usually needs a raise.", 12, Ui.MUTED, false));

            LinearLayout sens = card("Beat sensitivity");
            sensLabel = value(sens);
            SeekBar sb2 = seek(100, Math.round((prefs.sensitivity() - 0.5f) * 50f));
            sb2.setOnSeekBarChangeListener(new Seek() {
                @Override void changed(int v) { prefs.setSensitivity(0.5f + v / 50f); label(); }
            });
            sens.addView(sb2);

            TextView preview = Ui.primaryButton(c, "Preview the call screen");
            preview.setTextSize(15);
            preview.setOnClickListener(v -> startActivity(new Intent(c, IncomingCallActivity.class)
                    .putExtra(IncomingCallActivity.EXTRA_PREVIEW, true)));
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-1, -2);
            pl.setMargins(Ui.dp(c, 20), Ui.dp(c, 4), Ui.dp(c, 20), Ui.dp(c, 10));
            col.addView(preview, pl);

            TextView note = Ui.text(c, "Contacts and recents come from the phone's shared contact store, so everything your old phone app showed is already here.", 12, Ui.MUTED, false);
            note.setPadding(Ui.dp(c, 24), 0, Ui.dp(c, 24), Ui.dp(c, 24));
            col.addView(note);
        }

        LinearLayout card(String label) {
            Context c = MainActivity.this;
            LinearLayout card = new LinearLayout(c);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(Ui.rounded(Ui.SURFACE, Ui.dp(c, 22)));
            int p = Ui.dp(c, 18);
            card.setPadding(p, p, p, p);
            card.addView(Ui.caption(c, label, Ui.MUTED));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.setMargins(Ui.dp(c, 20), 0, Ui.dp(c, 20), Ui.dp(c, 12));
            col.addView(card, lp);
            return card;
        }

        TextView value(LinearLayout card) {
            TextView t = Ui.text(MainActivity.this, "", 15, Ui.TEXT, false);
            t.setPadding(0, Ui.dp(MainActivity.this, 8), 0, Ui.dp(MainActivity.this, 4));
            card.addView(t);
            return t;
        }

        TextView action(String s, View.OnClickListener l, boolean primary) {
            TextView b = primary ? Ui.primaryButton(MainActivity.this, s) : Ui.button(MainActivity.this, s, Ui.SURFACE2);
            b.setOnClickListener(l);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Ui.dp(MainActivity.this, 10);
            b.setLayoutParams(lp);
            return b;
        }

        LinearLayout.LayoutParams weight(boolean first) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            lp.topMargin = Ui.dp(MainActivity.this, 10);
            if (first) lp.rightMargin = Ui.dp(MainActivity.this, 8);
            return lp;
        }

        SeekBar seek(int max, int progress) {
            SeekBar s = new SeekBar(MainActivity.this);
            s.setMax(max);
            s.setProgress(progress);
            s.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
            s.setThumbTintList(ColorStateList.valueOf(Ui.ACCENT));
            s.setPadding(Ui.dp(MainActivity.this, 6), Ui.dp(MainActivity.this, 10), Ui.dp(MainActivity.this, 6), Ui.dp(MainActivity.this, 6));
            return s;
        }

        void openFullScreenSettings() {
            try {
                if (Build.VERSION.SDK_INT >= 34) {
                    startActivity(new Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                            Uri.parse("package:" + getPackageName())));
                    return;
                }
            } catch (Exception ignored) { }
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, getPackageName()));
        }

        abstract class Seek implements SeekBar.OnSeekBarChangeListener {
            abstract void changed(int v);
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) { if (user) changed(v); }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { AudioEngine.get().warmUp(MainActivity.this); }
        }

        void label() {
            int ms = prefs.syncOffsetMs();
            syncLabel.setText((ms >= 0 ? "+" : "") + ms + " ms");
            sensLabel.setText(String.format(Locale.US, "%.2f", prefs.sensitivity()));
        }

        @Override public View view() { return scroll; }

        @Override public void refresh() {
            boolean def = isDefaultDialer();
            roleStatus.setText(def ? "●  Active. BeatCall handles your calls." : "●  Not set. Calls still use your old phone app.");
            roleStatus.setTextColor(def ? Ui.GREEN : Ui.AMBER);

            boolean wakeOk = notificationsOk() && fullScreenOk();
            wakeStatus.setText(wakeOk ? "●  Ready. The screen wakes and shows the call screen."
                    : "●  Needs permission: allow notifications and full-screen calls so the screen can wake.");
            wakeStatus.setTextColor(wakeOk ? Ui.GREEN : Ui.AMBER);

            String v = prefs.videoName(), s = prefs.songName();
            videoStatus.setText(v != null ? v : "Animated aurora (built in)");
            videoRemove.setVisibility(v != null ? View.VISIBLE : View.GONE);
            songStatus.setText(s != null ? s : "None. Your system ringtone is analysed instead.");
            songRemove.setVisibility(s != null ? View.VISIBLE : View.GONE);
            label();
        }
    }
}
