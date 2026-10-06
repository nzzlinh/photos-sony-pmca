package org.bostwickenator.googlephotos;

import java.io.*;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Disposable capture-date cache. Upload history is stored separately in DB.TXT. */
final class PhotoDateIndex {
    private static final int VERSION = 1;
    private final Map<String, Entry> entries = new HashMap<>();
    private static class Entry {
        long size, modified;
        String capture;
        Entry(long size, long modified, String capture) {
            this.size = size; this.modified = modified; this.capture = capture;
        }
    }
    String get(File file) {
        Entry entry = entries.get(file.getAbsolutePath());
        return entry != null && entry.size == file.length() && entry.modified == file.lastModified()
                ? entry.capture : null;
    }
    void put(File file, String capture) {
        if (capture != null && !capture.isEmpty())
            entries.put(file.getAbsolutePath(), new Entry(file.length(), file.lastModified(), capture));
    }
    static PhotoDateIndex load(File storage) {
        PhotoDateIndex index = new PhotoDateIndex();
        try {
            DataInputStream input = new DataInputStream(new BufferedInputStream(new FileInputStream(storage)));
            try {
                if (input.readInt() != VERSION) return index;
                int count = input.readInt();
                if (count < 0 || count > 100000) return index;
                for (int i = 0; i < count; i++) {
                    String path = input.readUTF();
                    long size = input.readLong(), modified = input.readLong();
                    String capture = input.readUTF();
                    if (!PhotoDates.normalize(capture.replace('-', ':')).equals(capture)) throw new IOException();
                    index.entries.put(path, new Entry(size, modified, capture));
                }
            } finally { input.close(); }
        } catch (IOException ignored) { index.entries.clear(); }
        return index;
    }
    void save(File storage, List<File> files) {
        File temporary = new File(storage.getPath() + ".tmp");
        Map<String, Entry> current = new HashMap<>();
        for (File file : files) {
            if (get(file) != null) current.put(file.getAbsolutePath(), entries.get(file.getAbsolutePath()));
        }
        try {
            DataOutputStream output = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(temporary)));
            try {
                output.writeInt(VERSION);
                output.writeInt(current.size());
                for (Map.Entry<String, Entry> record : current.entrySet()) {
                    output.writeUTF(record.getKey());
                    Entry entry = record.getValue();
                    output.writeLong(entry.size); output.writeLong(entry.modified); output.writeUTF(entry.capture);
                }
            } finally { output.close(); }
            // A failed replacement leaves the old cache usable; never delete upload history.
            if (!temporary.renameTo(storage)) temporary.delete();
        } catch (IOException ignored) { temporary.delete(); }
    }
}
