package io.github.lettuceketchup.tvhome;

import android.content.Context;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

// config.json, shared by the home screen, the wallpaper manager and manage.py on the PC.
class Store {
    /** Android/media/<package>: ours without a permission, and adb can write to it (Android/data refuses adb on 11). */
    static File dir(Context c) {
        File[] d = c.getExternalMediaDirs();
        return d.length == 0 ? null : d[0];
    }

    static File file(Context c) { return new File(dir(c), "config.json"); }

    /** Empty when there is no file; null (and a message) when it can't be read, so nobody saves over it. */
    static JSONObject read(Context c) {
        File f = file(c);
        if (!f.exists()) return new JSONObject();
        try {
            return new JSONObject(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
        } catch (IOException | JSONException e) {
            Log.e("TvHome", "config.json", e);
            Toast.makeText(c, "config.json has an error: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return null;
        }
    }

    static void write(Context c, JSONObject o) {
        File tmp = new File(dir(c), "config.tmp");
        try {
            Files.write(tmp.toPath(), o.toString(2).getBytes(StandardCharsets.UTF_8));
            Files.move(tmp.toPath(), file(c).toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException | JSONException e) {
            Log.e("TvHome", "save", e);
            Toast.makeText(c, "Not saved: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /** A part of the config, added if it's missing. */
    static JSONObject part(JSONObject c, String key) {
        JSONObject o = c.optJSONObject(key);
        if (o == null) put(c, key, o = new JSONObject());
        return o;
    }

    static void put(JSONObject o, String key, Object value) {
        try { o.put(key, value); } catch (JSONException e) { throw new IllegalArgumentException(e); }
    }
}
