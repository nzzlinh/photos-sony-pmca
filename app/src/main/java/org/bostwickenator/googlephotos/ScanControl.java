package org.bostwickenator.googlephotos;

import java.io.InterruptedIOException;

/** Lets the user, or leaving the app, end a card scan at its next folder, database row or photo. */
class ScanControl {
    private volatile boolean stopped;
    final void stop() { stopped = true; }
    final void check() throws InterruptedIOException {
        if (stopped) throw new InterruptedIOException("Scan stopped");
    }
    /** Called on the scanning thread. */
    void progress(String detail) {}
}
