package org.bostwickenator.googlephotos;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Notices when the camera restarted during a fast upload.
 *
 * Earlier builds saw camera resets while streaming photos. A marker file exists only while fast uploads
 * run, so finding one at the start of a later batch means the last batch never got to finish.
 */
class UploadGuard {
    private final File marker;
    private boolean active;

    UploadGuard(File marker) { this.marker = marker; }

    /** Returns false when the previous batch was cut off; that report is given once. */
    boolean begin() throws IOException {
        if (active) return true;
        if (marker.exists()) {
            marker.delete();
            return false;
        }
        try {
            FileOutputStream output = new FileOutputStream(marker);
            try {
                output.write('1');
                output.getFD().sync(); // Must be on the card before a possible reset.
            } finally { output.close(); }
            active = true;
        } finally { if (!active) marker.delete(); }
        return true;
    }
    void end() {
        if (active) marker.delete();
        active = false;
    }
}
