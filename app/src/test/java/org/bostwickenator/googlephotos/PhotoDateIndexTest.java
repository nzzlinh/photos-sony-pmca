package org.bostwickenator.googlephotos;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class PhotoDateIndexTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();

    @Test public void largeIndexSurvivesRestartAndInvalidatesChangedAndRemovedPhotos() throws Exception {
        PhotoDateIndex index = new PhotoDateIndex();
        List<File> files = new ArrayList<>();
        File storage = directory.newFile("index");
        for (int i = 0; i < 3000; i++) {
            File file = directory.newFile("DSC" + i + ".JPG");
            files.add(file);
            index.put(file, "2026-10-06 12:00:00");
        }
        index.save(storage, files);
        PhotoDateIndex loaded = PhotoDateIndex.load(storage);
        int hits = 0;
        for (File file : files) if (loaded.get(file) != null) hits++;
        assertEquals(3000, hits);
        File changed = files.get(0);
        FileOutputStream output = new FileOutputStream(changed);
        output.write(1); output.close();
        assertNull(loaded.get(changed));
        File redated = files.get(1);
        assertTrue(redated.setLastModified(redated.lastModified() + 10000));
        assertNull(loaded.get(redated));
        File removed = files.remove(2);
        loaded.save(storage, files);
        PhotoDateIndex pruned = PhotoDateIndex.load(storage);
        assertNull(pruned.get(removed));
        assertEquals("2026-10-06 12:00:00", pruned.get(files.get(3)));
        assertNull(pruned.get(directory.newFile("NEW.JPG")));
    }

    @Test public void unknownDatesAndCorruptCachesAreRebuiltInsteadOfTrusted() throws Exception {
        File file = directory.newFile("photo.JPG"), storage = directory.newFile("index");
        PhotoDateIndex index = new PhotoDateIndex();
        index.put(file, "");
        assertNull(index.get(file));
        FileOutputStream output = new FileOutputStream(storage);
        output.write(new byte[] {0, 0, 0, 1, 0, 0, 0, 1}); output.close();
        assertNull(PhotoDateIndex.load(storage).get(file));
    }
}
