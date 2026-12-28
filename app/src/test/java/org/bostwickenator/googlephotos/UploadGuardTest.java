package org.bostwickenator.googlephotos;

import java.io.File;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class UploadGuardTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();

    @Test public void unfinishedBatchIsReportedOnce() throws Exception {
        File marker = new File(directory.getRoot(), "FAST.TMP");
        UploadGuard finished = new UploadGuard(marker);
        assertTrue(finished.begin());
        assertTrue(finished.begin());
        assertTrue(marker.exists());
        finished.end();
        assertFalse(marker.exists());

        assertTrue(new UploadGuard(marker).begin()); // The camera restarts before end().
        UploadGuard restarted = new UploadGuard(marker);
        assertFalse(restarted.begin());
        assertFalse(marker.exists());
        assertTrue(restarted.begin());
    }
    @Test public void unwritableMarkerIsNotMistakenForARestart() throws Exception {
        UploadGuard guard = new UploadGuard(new File(directory.getRoot(), "missing/FAST.TMP"));
        try { guard.begin(); fail("Missing marker was ignored"); }
        catch (java.io.IOException expected) {}
    }
}
