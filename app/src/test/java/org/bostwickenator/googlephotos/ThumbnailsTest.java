package org.bostwickenator.googlephotos;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import static org.junit.Assert.*;

public class ThumbnailsTest {
    private static final byte[] PREVIEW = {(byte) 0xff, (byte) 0xd8, 1, 2, 3, 4, (byte) 0xff, (byte) 0xd9};
    @Rule public TemporaryFolder card = new TemporaryFolder();

    /** TIFF data whose second directory points to the thumbnail, as in Sony's JPEG and RAW files. */
    private static byte[] tiff(ByteOrder order, int offset, int size) {
        ByteBuffer data = ByteBuffer.allocate(offset + PREVIEW.length).order(order);
        data.put((byte) (order == ByteOrder.LITTLE_ENDIAN ? 'I' : 'M')).put(data.get(0)).putShort((short) 42).putInt(8);
        data.putShort((short) 1).putShort((short) 0x110).putShort((short) 2).putInt(1).putInt(0).putInt(26);
        data.putShort((short) 2).putShort((short) 0x201).putShort((short) 4).putInt(1).putInt(offset)
                .putShort((short) 0x202).putShort((short) 4).putInt(1).putInt(size).putInt(0);
        data.position(offset);
        data.put(PREVIEW);
        return data.array();
    }
    private static byte[] jpeg(byte[] tiff) throws Exception {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        output.write(new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0, 0, 4, 0, 0, (byte) 0xff, (byte) 0xe1});
        output.write((tiff.length + 8) >> 8); output.write(tiff.length + 8);
        output.write("Exif\0\0".getBytes("US-ASCII"));
        output.write(tiff);
        output.write(new byte[] {(byte) 0xff, (byte) 0xda, 0, 2});
        return output.toByteArray();
    }
    private byte[] read(byte[] content) throws Exception {
        File file = card.newFile();
        FileOutputStream output = new FileOutputStream(file);
        output.write(content);
        output.close();
        return new Thumbnails().read(file);
    }
    @Test public void readsJpegAndRawInBothByteOrders() throws Exception {
        for (ByteOrder order : new ByteOrder[] {ByteOrder.LITTLE_ENDIAN, ByteOrder.BIG_ENDIAN}) {
            assertArrayEquals(PREVIEW, read(tiff(order, 100, PREVIEW.length)));
            assertArrayEquals(PREVIEW, read(jpeg(tiff(order, 100, PREVIEW.length))));
        }
    }
    @Test public void readsAThumbnailBeyondTheFirstBlock() throws Exception {
        assertArrayEquals(PREVIEW, read(tiff(ByteOrder.LITTLE_ENDIAN, 200000, PREVIEW.length)));
    }
    @Test public void damagedOrForeignFilesHaveNoThumbnail() throws Exception {
        assertNull(read(new byte[0]));
        assertNull(read(new byte[100000]));
        assertNull(read(new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xdb, 0, 4, 0, 0, 0, 0, 0, 0, 0, 0}));
        assertNull("size runs past the end of the file", read(tiff(ByteOrder.LITTLE_ENDIAN, 100, 5000)));
        assertNull(read(tiff(ByteOrder.LITTLE_ENDIAN, 100, -1)));
        byte[] whole = jpeg(tiff(ByteOrder.LITTLE_ENDIAN, 100, PREVIEW.length));
        for (int length = 0; length < whole.length - 12; length++) assertNull(read(java.util.Arrays.copyOf(whole, length)));
    }
    @Test public void oneReaderServesManyFiles() throws Exception {
        Thumbnails reader = new Thumbnails();
        File good = card.newFile(), empty = card.newFile();
        FileOutputStream output = new FileOutputStream(good);
        output.write(tiff(ByteOrder.BIG_ENDIAN, 100, PREVIEW.length));
        output.close();
        assertArrayEquals(PREVIEW, reader.read(good));
        assertNull("data of the previous file must not be reused", reader.read(empty));
    }
}
