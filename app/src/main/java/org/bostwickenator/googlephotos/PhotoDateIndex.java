package org.bostwickenator.googlephotos;

import java.io.*;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * Disposable capture dates by photo key; an empty date means the photo is known to have none. The file lives on the
 * card it describes. Upload history is separate, in DB.TXT.
 */
final class PhotoDateIndex {
    private static final int VERSION = 2;
    private final Map<String, String> dates = new HashMap<>();
    private boolean changed;

    String get(String key) { return dates.get(key); }
    int size() { return dates.size(); }
    boolean isChanged() { return changed; }
    void put(String key, String capture) {
        if (!capture.equals(dates.put(key, capture))) changed = true;
    }
    /** Drops photos that are no longer on the card. */
    void retain(Set<String> keys) { if (dates.keySet().retainAll(keys)) changed = true; }

    static PhotoDateIndex load(File storage) {
        PhotoDateIndex index = new PhotoDateIndex();
        try {
            DataInputStream input = new DataInputStream(new BufferedInputStream(new FileInputStream(storage), 8192));
            try {
                if (input.readInt() != VERSION) return index;
                int count = input.readInt();
                if (count < 0 || count > 100000) return index;
                for (int i = 0; i < count; i++) {
                    String key = input.readUTF(), capture = input.readUTF();
                    if (!capture.isEmpty() && !PhotoDates.normalize(capture.replace('-', ':')).equals(capture))
                        throw new IOException();
                    index.dates.put(key, capture);
                }
            } finally { input.close(); }
        } catch (IOException unusable) { index.dates.clear(); }
        return index;
    }
    void save(File storage, File temporary) throws IOException {
        boolean complete = false;
        try {
            DataOutputStream output = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(temporary), 8192));
            try {
                output.writeInt(VERSION);
                output.writeInt(dates.size());
                for (Map.Entry<String, String> entry : dates.entrySet()) {
                    output.writeUTF(entry.getKey());
                    output.writeUTF(entry.getValue());
                }
            } finally { output.close(); }
            // Some card drivers refuse to rename over an existing file.
            if (!temporary.renameTo(storage) && !(storage.delete() && temporary.renameTo(storage)))
                throw new IOException("rename failed");
            changed = false;
            complete = true;
        } finally { if (!complete) temporary.delete(); }
    }
}
