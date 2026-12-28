package org.bostwickenator.googlephotos;

import java.io.File;
import java.io.InterruptedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Lists photos by name only. Asking the card for each file's type, size or date took most of the old scan time, and
 * searching the whole card also picked up previews that are not photos.
 */
class FilesystemScanner {
    private static final long MAX_VIDEO_SIZE = 99L * 1024 * 1024;
    /** Where Sony cameras store XAVC S, AVCHD and older MP4 clips. */
    private static final String[] VIDEO_FOLDERS = {"PRIVATE/M4ROOT/CLIP", "PRIVATE/AVCHD/BDMV/STREAM", "MP_ROOT"};
    private static final Comparator<String> CAPTURE_ORDER = new Comparator<String>() {
        @Override public int compare(String a, String b) { return order(a).compareTo(order(b)); }
        /** Adobe RGB photos are _DSC1234, others DSC01234; both share one number sequence. */
        private String order(String name) { return name.startsWith("_DSC") ? "DSC0" + name.substring(4) : name; }
    };

    static boolean isFileAVideo(File file) { return isVideo(file.getName().toLowerCase(Locale.US)); }
    static boolean isRaw(File file) { return file.getName().toLowerCase(Locale.US).endsWith(".arw"); }
    private static boolean isVideo(String name) { return name.endsWith(".mts") || name.endsWith(".mp4"); }

    /** JPEG and RAW photos in DCIM, oldest first, then clips small enough to upload. */
    static List<File> scan(File card, boolean videos, ScanControl control) throws InterruptedIOException {
        List<File> files = new ArrayList<>();
        collect(new File(card, "DCIM"), files, true, videos, control);
        if (videos) for (String folder : VIDEO_FOLDERS) collect(new File(card, folder), files, false, true, control);
        return files;
    }
    private static void collect(File directory, List<File> files, boolean photos, boolean videos, ScanControl control)
            throws InterruptedIOException {
        control.check();
        String[] names = directory.list();
        if (names == null) return;
        Arrays.sort(names, CAPTURE_ORDER);
        for (String original : names) {
            if (original.startsWith(".")) continue; // Includes the ._DSC copies macOS leaves behind.
            String name = original.toLowerCase(Locale.US);
            if (photos && (name.endsWith(".jpg") || name.endsWith(".arw"))) files.add(new File(directory, original));
            else if (videos && isVideo(name)) {
                control.check();
                File video = new File(directory, original);
                if (video.length() < MAX_VIDEO_SIZE) files.add(video);
            } else if (name.indexOf('.') < 0) collect(new File(directory, original), files, photos, videos, control);
        }
    }
}
