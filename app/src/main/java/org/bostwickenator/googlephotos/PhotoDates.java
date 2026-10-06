package org.bostwickenator.googlephotos;

import android.content.Context;
import android.database.Cursor;
import android.media.ExifInterface;
import com.github.ma1co.openmemories.framework.DeviceInfo;
import com.github.ma1co.openmemories.framework.MediaManager;
import com.sony.scalar.media.AvindexContentInfo;
import com.sony.scalar.provider.AvindexStore;
import java.io.File;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Capture dates from the photo database, never the camera's current-time API. */
final class PhotoDates {
    final Map<File, String> captures = new HashMap<>();
    String latest = "";

    static String normalize(String value) {
        if (value == null || value.length() != 19 || value.charAt(4) != ':' || value.charAt(7) != ':'
                || value.charAt(10) != ' ' || value.charAt(13) != ':' || value.charAt(16) != ':') return "";
        int year = digits(value, 0, 4), month = digits(value, 5, 7), day = digits(value, 8, 10);
        int hour = digits(value, 11, 13), minute = digits(value, 14, 16), second = digits(value, 17, 19);
        if (year < 1 || month < 1 || month > 12 || day < 1 || hour < 0 || hour > 23
                || minute < 0 || minute > 59 || second < 0 || second > 59) return "";
        int[] days = {31, 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31};
        if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) days[1] = 29;
        return day <= days[month - 1] ? value.substring(0, 10).replace(':', '-') + value.substring(10) : "";
    }
    private static int digits(String value, int from, int to) {
        int result = 0;
        for (int i = from; i < to; i++) {
            char c = value.charAt(i);
            if (c < '0' || c > '9') return -1;
            result = result * 10 + c - '0';
        }
        return result;
    }
    static String databaseDate(String date, String time) {
        if (date == null || time == null) return "";
        date = date.replace("-", "").replace(":", "");
        time = time.replace(":", "");
        if (date.length() != 8 || time.length() > 6 || time.isEmpty()) return "";
        while (time.length() < 6) time = "0" + time;
        return normalize(date.substring(0, 4) + ":" + date.substring(4, 6) + ":" + date.substring(6)
                + " " + time.substring(0, 2) + ":" + time.substring(2, 4) + ":" + time.substring(4));
    }
    static String dcfKey(File file) {
        String folder = file.getParentFile().getName(), name = file.getName();
        int dot = name.lastIndexOf('.');
        name = name.toUpperCase(Locale.US);
        int prefix = name.startsWith("_DSC") ? 4 : name.startsWith("DSC") ? 3 : -1;
        if (folder.length() < 3 || dot != 8 || prefix < 0) return "";
        int directory = digits(folder, 0, 3), number = digits(name, prefix, dot);
        return directory >= 100 && directory <= 999 && number > 0 ? directory + "/" + number : "";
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
        File storage = new File(context.getFilesDir(), "photo-dates.idx");
        PhotoDateIndex index = PhotoDateIndex.load(storage);
        Map<String, String> cachedDcf = new HashMap<>();
        java.util.Set<String> changedDcf = new java.util.HashSet<>();
        int missing = 0, hits = 0;
        for (File file : files) {
            if (FilesystemScanner.isFileAVideo(file)) continue;
            String capture = index.get(file);
            if (capture == null) { missing++; changedDcf.add(dcfKey(file)); }
            else {
                result.captures.put(file, capture);
                String dcf = dcfKey(file);
                if (!dcf.isEmpty()) cachedDcf.put(dcf, capture);
                hits++;
            }
        }
        for (String dcf : changedDcf) cachedDcf.remove(dcf);
        Map<String, String> database = new HashMap<>();
        if (missing > 0) {
            try {
                if (DeviceInfo.getInstance().isCamera()) CameraReader.read(context, database, cachedDcf, result);
            } catch (Exception e) {
                com.github.ma1co.pmcademo.app.Logger.error("Photo database unavailable: " + e.getClass().getSimpleName());
            }
        }
        int exifReads = 0;
        for (File file : files) {
            String capture = result.captures.get(file);
            if (capture == null) {
                capture = database.get(dcfKey(file));
                if (capture == null) capture = database.get(key(file.getParentFile().getName(), file.getName()));
                if (capture == null && file.getName().toLowerCase(Locale.US).endsWith(".jpg")) {
                    exifReads++;
                    try { capture = normalize(new ExifInterface(file.getAbsolutePath()).getAttribute(ExifInterface.TAG_DATETIME)); }
                    catch (Exception e) { capture = ""; }
                }
                if (capture == null) capture = "";
                result.captures.put(file, capture);
                index.put(file, capture);
            }
            if (capture.compareTo(result.latest) > 0) result.latest = capture;
        }
        if (missing > 0) index.save(storage, files);
        com.github.ma1co.pmcademo.app.Logger.info("Dates: cached=" + hits + " missing=" + missing + " exif=" + exifReads);
        return result;
    }
    // Keep Sony runtime references isolated so the Android emulator can use EXIF fallback.
    private static class CameraReader {
        static void read(Context context, Map<String, String> dates, Map<String, String> cachedDcf, PhotoDates result) {
            android.net.Uri uri = MediaManager.create(context).getImageContentUri();
            boolean bulk = true;
            Cursor cursor;
            try {
                cursor = context.getContentResolver().query(uri, new String[] {
                        AvindexStore.Images.Media.DATA, AvindexStore.Images.Media.CONTENT_CREATED_LOCAL_DATE,
                        AvindexStore.Images.Media.CONTENT_CREATED_LOCAL_TIME, AvindexStore.Images.Media.DCF_FOLDER_NUMBER,
                        AvindexStore.Images.Media.DCF_FILE_NUMBER}, null, null, null);
            } catch (Exception unsupported) {
                bulk = false;
                cursor = context.getContentResolver().query(uri, new String[] {AvindexStore.Images.Media.DATA}, null, null, null);
            }
            if (cursor == null) return;
            int decoded = 0, direct = 0, reused = 0;
            try {
                while (cursor.moveToNext()) {
                    try {
                        try {
                            if (bulk && cursor.getColumnCount() >= 5) {
                                String capture = databaseDate(cursor.getString(1), cursor.getString(2));
                                int folder = cursor.getInt(3), number = cursor.getInt(4);
                                String dcf = folder + "/" + number;
                                boolean cached = capture.isEmpty() && cachedDcf.containsKey(dcf);
                                if (cached) capture = cachedDcf.get(dcf);
                                if (!capture.isEmpty() && folder >= 100 && folder <= 999 && number > 0) {
                                    dates.put(dcf, capture);
                                    if (capture.compareTo(result.latest) > 0) result.latest = capture;
                                    if (cached) reused++; else direct++;
                                    continue;
                                }
                            }
                        } catch (Exception unsupportedValue) { /* Decode this row through the legacy API. */ }
                        decoded++;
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
            com.github.ma1co.pmcademo.app.Logger.info("Dates DB: direct=" + direct + " reused=" + reused + " decoded=" + decoded);
        }
    }
}
