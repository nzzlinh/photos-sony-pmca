package org.bostwickenator.googlephotos;

import java.io.File;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class FilesystemScannerTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();
    @Test public void combinedScanFindsNestedMediaAndHonorsFilters() throws Exception {
        File folder = directory.newFolder("DCIM", "100MSDCF");
        File jpeg = new File(folder, "DSC00001.JPG"), raw = new File(folder, "DSC00001.ARW");
        assertTrue(jpeg.createNewFile()); assertTrue(raw.createNewFile());
        File video = directory.newFile("clip.MP4");
        directory.newFile("index.tmp");
        List<File> images = FilesystemScanner.getMediaFiles(directory.getRoot(), true, false);
        assertEquals(2, images.size()); assertTrue(images.contains(jpeg)); assertTrue(images.contains(raw));
        List<File> all = FilesystemScanner.getMediaFiles(directory.getRoot(), true, true);
        assertEquals(3, all.size()); assertTrue(all.contains(video));
        List<File> jpegOnly = FilesystemScanner.getMediaFiles(directory.getRoot(), false, false);
        assertEquals(java.util.Collections.singletonList(jpeg), jpegOnly);
    }
}
