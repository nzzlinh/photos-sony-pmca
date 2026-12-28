package org.bostwickenator.googlephotos;

import java.io.File;
import java.io.FileOutputStream;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ThreadTimesTest {
    @Rule public TemporaryFolder directory = new TemporaryFolder();
    private void stat(String path, String name, int user, int kernel) throws Exception {
        File folder = new File(directory.getRoot(), path);
        assertTrue(folder.isDirectory() || folder.mkdirs());
        FileOutputStream output = new FileOutputStream(new File(folder, "stat"));
        output.write(("7 (" + name + ") S 1 2 3 4 5 6 7 8 9 10 " + user + " " + kernel + " 0 0 20 0\n").getBytes("UTF-8"));
        output.close();
    }
    @Test public void reportsWhatEachThreadUsedSinceTheStart() throws Exception {
        stat("", "photos", 100, 50);
        stat("task/7", "photos", 80, 20);
        stat("task/8", "AsyncTask #1", 10, 0);
        ThreadTimes times = new ThreadTimes(directory.getRoot());
        stat("", "photos", 600, 150);
        stat("task/7", "photos", 180, 20);
        stat("task/8", "AsyncTask #1", 40, 20);
        stat("task/9", "new) thread", 150, 0);
        stat("task/10", "idle", 1, 0);
        String report = times.report();
        assertTrue(report, report.endsWith(" app=6000 ended=2990 new-thread=1500 photos=1000 AsyncTask-1=500"));
    }
    @Test public void missingInformationIsNotAFailure() {
        assertEquals("unavailable", new ThreadTimes(new File(directory.getRoot(), "none")).report());
    }
}
