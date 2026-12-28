package org.bostwickenator.googlephotos;

import java.io.EOFException;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;

/**
 * Reads the small JPEG that Sony stores near the start of every JPEG and RAW file. It is passed on as it is: decoding,
 * shrinking and caching it again took about 380 ms per photo on the a6000. One instance per thread.
 */
final class Thumbnails {
    /** Covers the metadata and thumbnail of a6000 files, which end within the first 53 KB. */
    private static final int HEAD = 64 * 1024, MAX_THUMBNAIL = 64 * 1024;
    private final byte[] head = new byte[HEAD];
    private int length, start;
    private boolean littleEndian;
    /** Time spent opening and reading files, for the log. */
    long openNanos, readNanos;

    /** The embedded JPEG, or null when the file has none. */
    byte[] read(File photo) throws IOException {
        long started = System.nanoTime();
        RandomAccessFile file = new RandomAccessFile(photo, "r");
        long opened = System.nanoTime();
        openNanos += opened - started;
        try {
            length = 0;
            for (int count; length < HEAD && (count = file.read(head, length, HEAD - length)) > 0; ) length += count;
            readNanos += System.nanoTime() - opened;
            start = tiffStart();
            if (start < 0) return null;
            littleEndian = head[start] == 'I';
            // The first directory describes the photo, the second its thumbnail.
            int first = directory(start + 4);
            int second = first < 0 ? -1 : directory(first + 2 + 12 * number(first, 2));
            if (second < 0) return null;
            int offset = -1, size = -1;
            for (int i = 0, entries = number(second, 2); i < entries; i++) {
                int entry = second + 2 + 12 * i, tag = number(entry, 2);
                if (tag == 0x201) offset = number(entry + 8, 4);
                else if (tag == 0x202) size = number(entry + 8, 4);
            }
            if (offset <= 0 || size < 4 || size > MAX_THUMBNAIL) return null;
            byte[] thumbnail = new byte[size];
            long position = (long) start + offset;
            if (position + size <= length) System.arraycopy(head, (int) position, thumbnail, 0, size);
            else {
                file.seek(position);
                file.readFully(thumbnail);
            }
            return (thumbnail[0] & 255) == 0xff && (thumbnail[1] & 255) == 0xd8 ? thumbnail : null;
        } catch (EOFException damaged) { return null; }
        finally { file.close(); }
    }
    /** RAW files start with TIFF data; JPEGs carry it in their Exif segment. */
    private int tiffStart() throws EOFException {
        if (isTiff(0)) return 0;
        littleEndian = false; // JPEG segment lengths.
        if (length < 4 || number(0, 2) != 0xffd8) return -1;
        for (int segment = 2; segment + 10 < length; segment += 2 + number(segment + 2, 2)) {
            int marker = number(segment, 2);
            if (marker < 0xffe0 || marker > 0xfffe) return -1; // Picture data: no Exif before it.
            if (marker == 0xffe1 && number(segment + 4, 4) == 0x45786966) return isTiff(segment + 10) ? segment + 10 : -1;
        }
        return -1;
    }
    private boolean isTiff(int at) {
        return at + 8 <= length && (head[at] == 'I' && head[at + 1] == 'I' && head[at + 2] == 42
                || head[at] == 'M' && head[at + 1] == 'M' && head[at + 3] == 42);
    }
    /** Follows a pointer to the next directory; -1 at the end of the list. */
    private int directory(int pointer) throws EOFException {
        int offset = number(pointer, 4);
        return offset <= 0 || offset >= length - start ? -1 : start + offset;
    }
    private int number(int at, int bytes) throws EOFException {
        if (at < 0 || at + bytes > length) throw new EOFException();
        int value = 0;
        for (int i = 0; i < bytes; i++) value = value << 8 | head[littleEndian ? at + bytes - 1 - i : at + i] & 255;
        return value;
    }
}
