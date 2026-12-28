package org.bostwickenator.googlephotos;

import android.content.Context;
import android.database.Cursor;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.SystemClock;
import com.github.ma1co.openmemories.framework.DeviceInfo;
import com.github.ma1co.openmemories.framework.MediaManager;
import com.github.ma1co.pmcademo.app.Logger;
import com.sony.scalar.media.AvindexContentInfo;
import com.sony.scalar.provider.AvindexStore;
import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Capture dates from the photo database, never the camera's current-time API. */
final class PhotoDates {
    /** Photos taken on the most recent capture day found on the card. */
    final Set<File> latestDay = new HashSet<>();
    String latest = "";
    /** Capture day of each photo, such as 2026-12-28; photos without a known date are left out. */
    final Map<File, String> days = new HashMap<>();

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
    /**
     * Neighbours with the same day as one entry, such as 2026-12-28*24/*1; null means no known day. Cards list photos
     * in the order they were taken, so thousands of them need only a short text.
     */
    static String runs(List<String> days) {
        StringBuilder text = new StringBuilder();
        for (int i = 0, start = 0; i < days.size(); i++) {
            String day = days.get(i) == null ? "" : days.get(i);
            if (i + 1 < days.size() && day.equals(days.get(i + 1) == null ? "" : days.get(i + 1))) continue;
            text.append(text.length() == 0 ? "" : "/").append(day).append('*').append(i + 1 - start);
            start = i + 1;
        }
        return text.toString();
    }
    static boolean sameDay(String capture, String reference) {
        return capture != null && reference != null && capture.length() >= 10 && reference.length() >= 10
                && capture.substring(0, 10).equals(reference.substring(0, 10));
    }
    /** A JPEG and the RAW of the same shot share a key, and so a capture date. */
    static String key(File file) {
        String dcf = dcfKey(file);
        return dcf.isEmpty() ? (file.getParentFile().getName() + "/" + file.getName()).toUpperCase(Locale.US) : dcf;
    }

    /**
     * Applies database rows, newest recording first, until the remaining rows can only repeat what is known. A card
     * that was formatted and reused shows different dates in its newest rows, so it is read again in full.
     */
    static final class Rows {
        static final int ENOUGH = 20, ENOUGH_WITH_MISSING = 100, FEW_MISSING = 50;
        private final PhotoDateIndex index;
        private final Set<String> missing;
        private int repeated;
        Rows(PhotoDateIndex index, Set<String> missing) { this.index = index; this.missing = missing; }
        void add(String key, String capture) {
            String known = index.get(key);
            if (missing.remove(key) || known != null && !known.equals(capture)) {
                index.put(key, capture);
                repeated = 0;
            } else if (known != null) repeated++;
        }
        boolean settled() {
            return missing.isEmpty() ? repeated >= ENOUGH
                    : missing.size() <= FEW_MISSING && repeated >= ENOUGH_WITH_MISSING;
        }
    }

    static PhotoDates read(Context context, List<File> files, ScanControl control) throws InterruptedIOException {
        PhotoDates result = new PhotoDates();
        File storage = FileGetter.getFile("DATES.IDX");
        PhotoDateIndex index = PhotoDateIndex.load(storage);
        Map<String, File> jpegs = new HashMap<>();
        Set<String> present = new HashSet<>(), missing = new HashSet<>();
        String[] keys = new String[files.size()];
        for (int i = 0; i < keys.length; i++) {
            File file = files.get(i);
            if (FilesystemScanner.isFileAVideo(file)) continue;
            String key = keys[i] = key(file);
            present.add(key);
            if (index.get(key) != null) continue;
            missing.add(key);
            if (!FilesystemScanner.isRaw(file)) jpegs.put(key, file);
        }
        index.retain(present);
        int found = missing.size();
        long started = SystemClock.elapsedRealtime();
        if (!present.isEmpty() && DeviceInfo.getInstance().isCamera()) {
            try { CameraReader.read(context, index, missing, control); }
            catch (InterruptedIOException stopped) { throw stopped; }
            catch (Exception e) { Logger.error("Photo database unavailable: " + e.getClass().getSimpleName()); }
        }
        long database = SystemClock.elapsedRealtime();
        int exif = 0;
        for (String key : missing) {
            control.check();
            File jpeg = jpegs.get(key);
            String capture = "";
            if (jpeg != null) {
                if (exif++ % 25 == 0) control.progress("Reading photo dates…");
                try { capture = normalize(new ExifInterface(jpeg.getAbsolutePath()).getAttribute(ExifInterface.TAG_DATETIME)); }
                catch (IOException unreadable) { continue; } // Tried again by the next scan.
            }
            index.put(key, capture);
        }
        control.check();
        if (index.isChanged()) {
            try { index.save(storage, FileGetter.getFile("DATES.TMP")); }
            catch (IOException e) { Logger.error("Photo date index not saved: " + e.getMessage()); }
        }
        String[] captures = new String[keys.length];
        for (int i = 0; i < keys.length; i++) {
            captures[i] = keys[i] == null ? null : index.get(keys[i]);
            if (captures[i] != null && captures[i].compareTo(result.latest) > 0) result.latest = captures[i];
        }
        Map<String, String> shared = new HashMap<>(); // One text per day, not per photo.
        for (int i = 0; i < keys.length; i++) {
            if (sameDay(captures[i], result.latest)) result.latestDay.add(files.get(i));
            if (captures[i] == null || captures[i].length() < 10) continue;
            String day = captures[i].substring(0, 10);
            if (!shared.containsKey(day)) shared.put(day, new String(day));
            result.days.put(files.get(i), shared.get(day));
        }
        Logger.info("Dates: known=" + (index.size() - found) + " new=" + found + " databaseMs=" + (database - started)
                + " exif=" + exif + " exifMs=" + (SystemClock.elapsedRealtime() - database));
        return result;
    }

    // Keep Sony runtime references isolated so the Android emulator can use EXIF fallback.
    private static class CameraReader {
        static void read(Context context, PhotoDateIndex index, Set<String> missing, ScanControl control)
                throws InterruptedIOException {
            Uri uri = MediaManager.create(context).getImageContentUri();
            String[] columns = {AvindexStore.Images.Media.DATA, AvindexStore.Images.Media.CONTENT_CREATED_LOCAL_DATE,
                    AvindexStore.Images.Media.CONTENT_CREATED_LOCAL_TIME, AvindexStore.Images.Media.DCF_FOLDER_NUMBER,
                    AvindexStore.Images.Media.DCF_FILE_NUMBER};
            boolean ordered = true, bulk = true;
            Cursor cursor;
            try { cursor = context.getContentResolver().query(uri, columns, null, null, "rec_order DESC"); }
            catch (Exception unsupported) {
                ordered = bulk = false;
                cursor = context.getContentResolver().query(uri, new String[] {AvindexStore.Images.Media.DATA}, null, null, null);
            }
            if (cursor == null) return;
            Rows rows = new Rows(index, missing);
            int read = 0, decoded = 0;
            try {
                while ((!ordered || !rows.settled()) && cursor.moveToNext()) {
                    control.check();
                    if (read++ % 250 == 0) control.progress(read == 1 ? "Checking photo database…" : "Checking photo database… " + read);
                    try {
                        String key = "", capture = "";
                        if (bulk) {
                            capture = databaseDate(cursor.getString(1), cursor.getString(2));
                            int folder = cursor.getInt(3), number = cursor.getInt(4);
                            if (folder >= 100 && folder <= 999 && number > 0) key = folder + "/" + number;
                            // Photos deleted from the card, or already dated, are not worth decoding.
                            if (capture.isEmpty() && !key.isEmpty() && !missing.contains(key)) continue;
                        }
                        if (key.isEmpty() || capture.isEmpty()) {
                            decoded++;
                            AvindexContentInfo info = AvindexStore.Images.Media.getImageInfo(cursor.getString(0));
                            try {
                                String folder = info.getAttribute(AvindexContentInfo.TAG_DCF_TBL_DIR_NAME);
                                String name = info.getAttribute(AvindexContentInfo.TAG_DCF_TBL_FILE_NAME);
                                capture = normalize(info.getAttribute(AvindexContentInfo.TAG_DATETIME));
                                if (folder == null || name == null) continue;
                                folder = new File(folder).getName();
                                name = new File(name).getName();
                                key = key(new File(folder, name.indexOf('.') < 0 ? name + ".JPG" : name));
                            } finally { info.recycle(); }
                        }
                        if (!capture.isEmpty()) rows.add(key, capture);
                    } catch (Exception ignored) { /* A corrupt row must not hide the rest of the card. */ }
                }
            } finally { cursor.close(); }
            Logger.info("Dates DB: rows=" + read + " decoded=" + decoded + " unresolved=" + missing.size());
        }
    }
}
