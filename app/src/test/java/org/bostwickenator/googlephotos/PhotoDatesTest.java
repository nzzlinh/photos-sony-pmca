package org.bostwickenator.googlephotos;

import org.junit.Test;
import static org.junit.Assert.*;

public class PhotoDatesTest {
    @Test public void captureDatesUsePhotoDayAcrossMidnightAndInvalidMetadata() {
        assertEquals("2024-02-29 23:59:59", PhotoDates.normalize("2024:02:29 23:59:59"));
        assertEquals("", PhotoDates.normalize("2025:02:29 10:00:00"));
        assertEquals("", PhotoDates.normalize("2026:10:32 10:00:00"));
        assertEquals("", PhotoDates.normalize(""));
        assertEquals("", PhotoDates.normalize(null));
        String latest = PhotoDates.normalize("2026:01:01 00:00:01");
        assertFalse(PhotoDates.sameDay(PhotoDates.normalize("2025:12:31 23:59:59"), latest));
        assertTrue(PhotoDates.sameDay(PhotoDates.normalize("2026:01:01 23:59:59"), latest));
        assertFalse(PhotoDates.sameDay(null, latest));
        assertFalse(PhotoDates.sameDay(latest, ""));
    }
    @Test public void daysArePackedIntoRuns() {
        assertEquals("2026-10-06*2/*1/2026-10-06*1/2026-10-07*3", PhotoDates.runs(java.util.Arrays.asList("2026-10-06", "2026-10-06",
                null, "2026-10-06", "2026-10-07", "2026-10-07", "2026-10-07")));
        assertEquals("*2", PhotoDates.runs(java.util.Arrays.asList((String) null, null)));
        assertEquals("", PhotoDates.runs(java.util.Collections.<String>emptyList()));
    }
    @Test public void bulkDatesAndDcfPairsUseStrictLocalCaptureTimes() {
        assertEquals("2026-10-06 00:00:07", PhotoDates.databaseDate("20261006", "7"));
        assertEquals("2026-10-06 23:59:59", PhotoDates.databaseDate("2026-10-06", "23:59:59"));
        assertEquals("", PhotoDates.databaseDate("20250229", "120000"));
        assertEquals("", PhotoDates.databaseDate("20261006", "240000"));
        assertEquals("", PhotoDates.databaseDate("20261006", "1234567"));
        assertEquals("", PhotoDates.databaseDate("20261006", null));
        assertEquals("", PhotoDates.normalize("2026:10:06 0x:00:00"));
        assertEquals("", PhotoDates.normalize("1900:02:29 00:00:00"));
        assertEquals("2000-02-29 00:00:00", PhotoDates.normalize("2000:02:29 00:00:00"));
        java.io.File jpeg = new java.io.File("/DCIM/100MSDCF/DSC00001.JPG");
        java.io.File raw = new java.io.File("/DCIM/100MSDCF/DSC00001.ARW");
        assertEquals("100/1", PhotoDates.dcfKey(jpeg));
        assertEquals("100/1", PhotoDates.dcfKey(new java.io.File("/DCIM/100MSDCF/_DSC0001.JPG")));
        assertEquals("", PhotoDates.dcfKey(new java.io.File("/DCIM/100MSDCF/IMG00001.JPG")));
        assertEquals(PhotoDates.dcfKey(jpeg), PhotoDates.dcfKey(raw));
        assertNotEquals(PhotoDates.dcfKey(jpeg), PhotoDates.dcfKey(new java.io.File("/DCIM/101MSDCF/DSC00001.JPG")));
        assertEquals("", PhotoDates.dcfKey(new java.io.File("/photos/picture.jpg")));
        assertEquals(PhotoDates.key(jpeg), PhotoDates.key(raw));
        assertEquals("PHOTOS/PICTURE.JPG", PhotoDates.key(new java.io.File("/photos/picture.jpg")));
    }
}
