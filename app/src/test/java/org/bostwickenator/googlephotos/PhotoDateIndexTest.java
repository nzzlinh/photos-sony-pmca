package org.bostwickenator.googlephotos;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class PhotoDateIndexTest {
    private static final String DATE = "2026-10-06 12:00:00", OTHER = "2026-12-28 09:00:00";
    @Rule public TemporaryFolder directory = new TemporaryFolder();

    private static PhotoDateIndex index(int photos) {
        PhotoDateIndex index = new PhotoDateIndex();
        for (int i = 1; i <= photos; i++) index.put("100/" + i, DATE);
        return index;
    }
    @Test public void savedIndexSurvivesRestartAndIsWrittenOnlyWhenChanged() throws Exception {
        File storage = new File(directory.getRoot(), "DATES.IDX"), temporary = new File(directory.getRoot(), "DATES.TMP");
        PhotoDateIndex index = index(3000);
        index.put("100/3001", "");
        assertTrue(index.isChanged());
        index.save(storage, temporary);
        assertFalse(temporary.exists());
        PhotoDateIndex loaded = PhotoDateIndex.load(storage);
        assertEquals(3001, loaded.size());
        assertEquals(DATE, loaded.get("100/1500"));
        assertEquals("a photo known to have no date is remembered", "", loaded.get("100/3001"));
        assertNull(loaded.get("100/4000"));
        loaded.put("100/1", DATE);
        Set<String> all = new HashSet<>();
        for (int i = 1; i <= 3001; i++) all.add("100/" + i);
        loaded.retain(all);
        assertFalse(loaded.isChanged());
        loaded.retain(new HashSet<>(Arrays.asList("100/1", "100/2")));
        assertTrue(loaded.isChanged());
        loaded.save(storage, temporary); // Replaces the existing file.
        assertEquals(2, PhotoDateIndex.load(storage).size());
    }
    @Test public void corruptIndexIsRebuiltInsteadOfTrusted() throws Exception {
        File storage = directory.newFile("DATES.IDX");
        FileOutputStream output = new FileOutputStream(storage);
        output.write(new byte[] {0, 0, 0, 2, 0, 0, 0, 1}); output.close();
        assertEquals(0, PhotoDateIndex.load(storage).size());
        assertEquals(0, PhotoDateIndex.load(new File(directory.getRoot(), "absent")).size());
    }

    /** Feeds rows newest first, as the camera does, and returns how many were needed. */
    private static int feed(PhotoDateIndex index, Set<String> missing, int newest, String recentDate, int recentFrom) {
        PhotoDates.Rows rows = new PhotoDates.Rows(index, missing);
        int read = 0;
        for (int i = newest; i >= 1 && !rows.settled(); i--, read++) rows.add("100/" + i, i >= recentFrom ? recentDate : DATE);
        return read;
    }
    @Test public void unchangedCardNeedsOnlyItsNewestRows() {
        PhotoDateIndex index = index(3000);
        assertEquals(20, feed(index, new HashSet<String>(), 3000, DATE, 3001));
    }
    @Test public void newPhotosAreFoundWithoutReadingTheWholeDatabase() {
        PhotoDateIndex index = index(3000);
        Set<String> missing = new HashSet<>(Arrays.asList("100/3001", "100/3002"));
        assertEquals(22, feed(index, missing, 3002, OTHER, 3001));
        assertTrue(missing.isEmpty());
        assertEquals(OTHER, index.get("100/3002"));
    }
    @Test public void photosTheDatabaseDoesNotKnowDoNotForceAFullRead() {
        PhotoDateIndex index = index(3000);
        assertEquals(100, feed(index, new HashSet<>(Arrays.asList("200/1")), 3000, DATE, 3001));
    }
    @Test public void reusedNumbersAfterFormattingAreReadAgain() {
        PhotoDateIndex index = index(3000);
        feed(index, new HashSet<String>(), 3000, OTHER, 1);
        assertEquals(OTHER, index.get("100/1"));
    }
    @Test public void firstScanReadsEveryRow() {
        PhotoDateIndex index = new PhotoDateIndex();
        Set<String> missing = new HashSet<>();
        for (int i = 1; i <= 3000; i++) missing.add("100/" + i);
        assertEquals(3000, feed(index, missing, 3000, DATE, 3001));
        assertTrue(missing.isEmpty());
    }
}
