package org.bostwickenator.googlephotos;

import java.io.File;
import java.io.InterruptedIOException;
import java.io.RandomAccessFile;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class FilesystemScannerTest {
    @Rule public TemporaryFolder card = new TemporaryFolder();
    private void create(String... paths) throws Exception {
        for (String path : paths) {
            File file = new File(card.getRoot(), path);
            assertTrue(file.getParentFile().isDirectory() || file.getParentFile().mkdirs());
            assertTrue(file.createNewFile());
        }
    }
    private List<String> scan(boolean videos) throws Exception {
        List<String> names = new ArrayList<>();
        for (File file : FilesystemScanner.scan(card.getRoot(), videos, new ScanControl()))
            names.add(file.getParentFile().getName() + "/" + file.getName());
        return names;
    }
    @Test public void listsPhotosInCaptureOrderAndIgnoresWhatIsNotAPhoto() throws Exception {
        create("DCIM/101MSDCF/DSC00003.JPG", "DCIM/100MSDCF/DSC00002.ARW", "DCIM/100MSDCF/_DSC0001.JPG",
                "DCIM/100MSDCF/DSC00002.JPG", "DCIM/100MSDCF/._DSC0001.JPG", "DCIM/100MSDCF/index.tmp",
                "PRIVATE/M4ROOT/THMBNL/C0001T01.JPG", "RECIPLAB/card.JPG");
        assertEquals(Arrays.asList("100MSDCF/_DSC0001.JPG", "100MSDCF/DSC00002.ARW", "100MSDCF/DSC00002.JPG",
                "101MSDCF/DSC00003.JPG"), scan(false));
    }
    @Test public void clipsAreIncludedOnlyWhenEnabledAndSmallEnough() throws Exception {
        create("DCIM/100MSDCF/DSC00001.JPG", "PRIVATE/M4ROOT/CLIP/C0001.MP4", "PRIVATE/M4ROOT/CLIP/C0002.MP4",
                "PRIVATE/AVCHD/BDMV/STREAM/00001.MTS");
        RandomAccessFile large = new RandomAccessFile(new File(card.getRoot(), "PRIVATE/M4ROOT/CLIP/C0002.MP4"), "rw");
        large.setLength(99L * 1024 * 1024); large.close();
        assertEquals(1, scan(false).size());
        assertEquals(Arrays.asList("100MSDCF/DSC00001.JPG", "CLIP/C0001.MP4", "STREAM/00001.MTS"), scan(true));
    }
    @Test public void emptyCardAndStoppedScan() throws Exception {
        assertTrue(scan(true).isEmpty());
        ScanControl control = new ScanControl();
        control.stop();
        try { FilesystemScanner.scan(card.getRoot(), false, control); fail("a stopped scan must end"); }
        catch (InterruptedIOException expected) { }
    }
}
