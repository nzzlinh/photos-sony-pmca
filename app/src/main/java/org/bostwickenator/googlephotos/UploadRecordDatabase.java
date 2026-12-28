package org.bostwickenator.googlephotos;

import com.github.ma1co.pmcademo.app.Logger;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

/** Upload history: one path per line in DB.TXT. Used by the scan, upload and UI threads. */
public class UploadRecordDatabase {
    private static final String FILE_NAME = "DB.TXT";
    private static UploadRecordDatabase theUploadRecordDatabase;
    private final Set<File> files = new HashSet<>();

    private UploadRecordDatabase() {
        File storage = FileGetter.getFile(FILE_NAME);
        if (!storage.exists()) return;
        try {
            BufferedReader reader = new BufferedReader(new FileReader(storage), 8192);
            try {
                String fileName;
                while ((fileName = reader.readLine()) != null) if (!fileName.isEmpty()) files.add(new File(fileName));
            } finally { reader.close(); }
        } catch (IOException e) { Logger.error("Upload history not read: " + e.getMessage()); }
    }

    public static synchronized UploadRecordDatabase getInstance() {
        if (theUploadRecordDatabase == null) theUploadRecordDatabase = new UploadRecordDatabase();
        return theUploadRecordDatabase;
    }

    public synchronized int getUploadedCount() { return files.size(); }
    synchronized boolean contains(File file) { return files.contains(file); }

    synchronized void addFile(File file) {
        if (!files.add(file)) return;
        try {
            BufferedWriter writer = new BufferedWriter(new FileWriter(FileGetter.getFile(FILE_NAME), true));
            try {
                writer.append(file.getAbsolutePath());
                writer.newLine();
            } finally { writer.close(); }
        } catch (IOException e) { Logger.error("Upload history not saved: " + e.getMessage()); }
    }

    public synchronized void clearDatabase() {
        files.clear();
        FileGetter.getFile(FILE_NAME).delete();
    }
}
