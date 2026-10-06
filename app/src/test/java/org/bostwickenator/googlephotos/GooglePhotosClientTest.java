package org.bostwickenator.googlephotos;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.junit.Test;
import static org.junit.Assert.*;

public class GooglePhotosClientTest {
    @Test public void partialStreamReadsMustNotTruncatePhotos() throws Exception {
        byte[] bytes = new byte[200000];
        for (int i = 0; i < bytes.length; i++) bytes[i] = (byte) i;
        ByteArrayInputStream input = new ByteArrayInputStream(bytes) {
            @Override public synchronized int read(byte[] b, int offset, int length) {
                return super.read(b, offset, Math.min(length, 137));
            }
        };
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        GooglePhotosClient.copy(input, output);
        assertArrayEquals(bytes, output.toByteArray());
    }
    @Test public void mediaCreationRequiresConfirmedSuccessEvenWithHttp200() throws Exception {
        GooglePhotosClient.validateMediaResponse("{\"newMediaItemResults\":[{\"status\":{\"code\":0},\"mediaItem\":{\"id\":\"created\"}}]}");
        GooglePhotosClient.validateMediaResponse("{\"newMediaItemResults\":[{\"status\":{\"message\":\"Success\"},\"mediaItem\":{\"id\":\"created\"}}]}");
        for (String body : new String[] {
                "{\"newMediaItemResults\":[{\"status\":{\"code\":3}}]}",
                "{\"newMediaItemResults\":[{\"status\":{\"code\":0}}]}",
                "{\"newMediaItemResults\":[]}", "{}", "not JSON"}) {
            try { GooglePhotosClient.validateMediaResponse(body); fail("Unconfirmed upload accepted"); }
            catch (IOException expected) { assertNotNull(expected.getMessage()); }
        }
    }
    @Test public void httpErrorsIdentifyStageAndStatus() {
        assertTrue(GooglePhotosClient.httpMessage("Saving photo", 403).contains("Saving photo HTTP 403"));
        assertTrue(GooglePhotosClient.httpMessage("Photo upload", 401).contains("Sign-in expired"));
    }
}
