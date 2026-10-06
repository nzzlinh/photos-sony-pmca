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
}
