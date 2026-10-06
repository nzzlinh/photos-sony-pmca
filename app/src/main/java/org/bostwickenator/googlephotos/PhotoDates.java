package org.bostwickenator.googlephotos;

import android.content.Context;
import android.database.Cursor;
import android.media.ExifInterface;
import com.github.ma1co.openmemories.framework.DeviceInfo;
import com.github.ma1co.openmemories.framework.MediaManager;
import com.sony.scalar.media.AvindexContentInfo;
import com.sony.scalar.provider.AvindexStore;
import java.io.File;
import java.text.SimpleDateFormat;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/** Capture dates from the photo database, never the camera's current-time API. */
final class PhotoDates {
    final Map<File, String> captures = new HashMap<>();
    String latest = "";

    static String normalize(String value) {
        if (value == null || !value.matches("\\d{4}:\\d{2}:\\d{2} \\d{2}:\\d{2}:\\d{2}")) return "";
        try {
            SimpleDateFormat parser = new SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US);
            parser.setTimeZone(TimeZone.getTimeZone("UTC"));
            parser.setLenient(false);
            parser.parse(value);
            return value.substring(0, 10).replace(':', '-') + value.substring(10);
        } catch (java.text.ParseException e) { return ""; }
    }
    static boolean sameDay(String capture, String reference) {
        return capture != null && reference != null && capture.length() >= 10 && reference.length() >= 10
                && capture.substring(0, 10).equals(reference.substring(0, 10));
    }
    private static String key(String folder, String name) {
        folder = new File(folder).getName();
        name = new File(name).getName();
        int dot = name.lastIndexOf('.');
        return (folder + "/" + (dot < 0 ? name : name.substring(0, dot))).toUpperCase(Locale.US);
    }
    static PhotoDates read(Context context, List<File> files) {
        PhotoDates result = new PhotoDates();
        Map<String, String> database = new HashMap<>();
        try {
            if (DeviceInfo.getInstance().isCamera()) CameraReader.read(context, database, result);
        } catch (Exception e) {
            com.github.ma1co.pmcademo.app.Logger.error("Photo database unavailable: " + e.getClass().getSimpleName());
        }
        for (File file : files) {
            String capture = database.get(key(file.getParentFile().getName(), file.getName()));
            if (capture == null && file.getName().toLowerCase(Locale.US).endsWith(".jpg")) {
                try { capture = normalize(new ExifInterface(file.getAbsolutePath()).getAttribute(ExifInterface.TAG_DATETIME)); }
                catch (Exception e) { capture = ""; }
            }
            if (capture == null) capture = "";
            result.captures.put(file, capture);
            if (capture.compareTo(result.latest) > 0) result.latest = capture;
        }
        return result;
    }
    // Keep Sony runtime references isolated so the Android emulator can use EXIF fallback.
    private static class CameraReader {
        static void read(Context context, Map<String, String> dates, PhotoDates result) {
            Cursor cursor = context.getContentResolver().query(MediaManager.create(context).getImageContentUri(),
                    new String[] {AvindexStore.Images.Media.DATA}, null, null, null);
            if (cursor == null) return;
            try {
                while (cursor.moveToNext()) {
                    try {
                        AvindexContentInfo info = AvindexStore.Images.Media.getImageInfo(cursor.getString(0));
                        String capture = normalize(info.getAttribute(AvindexContentInfo.TAG_DATETIME));
                        String name = info.getAttribute(AvindexContentInfo.TAG_DCF_TBL_FILE_NAME);
                        String folder = info.getAttribute(AvindexContentInfo.TAG_DCF_TBL_DIR_NAME);
                        if (name != null && folder != null && !capture.isEmpty()) {
                            dates.put(key(folder, name), capture);
                            if (capture.compareTo(result.latest) > 0) result.latest = capture;
                        }
                    } catch (Exception ignored) { /* A corrupt row must not hide the rest of the card. */ }
                }
            } finally { cursor.close(); }
        }
    }
}
