package com.lunyx.beatcall;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Settings plus the private copies of the wallpaper video and ring song. */
public final class Prefs {
    private final SharedPreferences sp;
    private final File dir;

    public Prefs(Context c) {
        Context app = c.getApplicationContext();
        sp = app.getSharedPreferences("beatcall", Context.MODE_PRIVATE);
        dir = app.getFilesDir();
    }

    public File videoTarget() { return new File(dir, "wallpaper.mp4"); }
    public File songTarget() { return new File(dir, "ringsong.bin"); }

    public File videoFile() { File f = videoTarget(); return f.isFile() && f.length() > 0 ? f : null; }
    public File songFile() { File f = songTarget(); return f.isFile() && f.length() > 0 ? f : null; }

    public String videoName() { return videoFile() == null ? null : sp.getString("videoName", "wallpaper.mp4"); }
    public String songName() { return songFile() == null ? null : sp.getString("songName", "song"); }
    public void setVideoName(String n) { sp.edit().putString("videoName", n).apply(); }
    public void setSongName(String n) { sp.edit().putString("songName", n).apply(); }

    public int syncOffsetMs() { return sp.getInt("sync", 0); }
    public void setSyncOffsetMs(int v) { sp.edit().putInt("sync", v).apply(); }

    public float sensitivity() { return sp.getFloat("sens", 1f); }
    public void setSensitivity(float v) { sp.edit().putFloat("sens", v).apply(); }

    public void clearVideo() { videoTarget().delete(); }
    public void clearSong() { songTarget().delete(); }

    /** Copies a picked document into private storage. Blocking: call off the UI thread. */
    public static String importUri(Context c, Uri uri, File dest) throws IOException {
        ContentResolver cr = c.getContentResolver();
        String name = null;
        try (Cursor cur = cr.query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) name = cur.getString(0);
        } catch (Exception ignored) { }
        File tmp = new File(dest.getPath() + ".tmp");
        try (InputStream in = cr.openInputStream(uri); OutputStream out = new FileOutputStream(tmp)) {
            if (in == null) throw new IOException("cannot open " + uri);
            byte[] b = new byte[1 << 16];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
        }
        if (dest.exists() && !dest.delete()) throw new IOException("cannot replace " + dest);
        if (!tmp.renameTo(dest)) throw new IOException("cannot move into place");
        return name != null ? name : dest.getName();
    }
}
