package org.bostwickenator.googlephotos;

import android.os.Environment;

import java.io.File;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

class FilesystemScanner {

    private static final String[] rawFormats = {".arw"};
    private static final String[] jpegFormats = {".jpg"};
    private static final String[] videoFormats = {".mts", ".mp4"};

    public static List<File> getRawsOnExternalStorage() {
        return getFilteredFileList(Environment.getExternalStorageDirectory(), rawFormats);
    }

    public static List<File> getJpegsOnExternalStorage() {
        return getFilteredFileList(Environment.getExternalStorageDirectory(), jpegFormats);
    }

    public static List<File> getVideosOnExternalStorage() {
        List<File> ret = getFilteredFileList(Environment.getExternalStorageDirectory(), videoFormats);
        Iterator<File> iterator = ret.iterator();
        while (iterator.hasNext()){
            File file = iterator.next();
            if (file.length() >= 99 * 1024 * 1024) {
                iterator.remove();
            }
        }
        return ret;
    }

    public static boolean isFileAVideo(File file){
        for(String suffix : videoFormats) {
            if(file.getName().toLowerCase().endsWith(suffix)){
                return true;
            }
        }
        return false;
    }

    static List<File> getMediaFiles(File directory, boolean raw, boolean videos) {
        List<String> extensions = new ArrayList<>();
        extensions.add(".jpg");
        if (raw) extensions.add(".arw");
        if (videos) { extensions.add(".mts"); extensions.add(".mp4"); }
        List<File> files = getFilteredFileList(directory, extensions.toArray(new String[extensions.size()]));
        Iterator<File> iterator = files.iterator();
        while (iterator.hasNext()) {
            File file = iterator.next();
            if (isFileAVideo(file) && file.length() >= 99L * 1024 * 1024) iterator.remove();
        }
        return files;
    }

    private static List<File> getFilteredFileList(File directory, String... extensions) {
        List<File> filtered = new ArrayList<>();
        collect(directory, filtered, extensions);
        return filtered;
    }
    private static void collect(File directory, List<File> filtered, String[] extensions) {
        File[] children = directory.listFiles();
        if (children == null) return;
        for (File child : children) {
            if (child.isDirectory()) collect(child, filtered, extensions);
            else {
                String name = child.getName().toLowerCase(java.util.Locale.US);
                for (String extension : extensions) {
                    if (name.endsWith(extension)) { filtered.add(child); break; }
                }
            }
        }
    }
}
