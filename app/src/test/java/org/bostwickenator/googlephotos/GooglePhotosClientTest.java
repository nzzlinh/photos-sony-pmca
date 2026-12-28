package org.bostwickenator.googlephotos;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

public class GooglePhotosClientTest {
    private static final String SAVED = "{\"status\":{\"code\":0},\"mediaItem\":{\"id\":\"created\"}}";
    private static List<GooglePhotosClient.MediaResult> results(int expected, String... answers) throws IOException {
        StringBuilder body = new StringBuilder("{\"newMediaItemResults\":[");
        for (int i = 0; i < answers.length; i++) body.append(i == 0 ? "" : ",").append(answers[i]);
        return GooglePhotosClient.mediaResults(body + "]}", Arrays.asList("a", "b", "c").subList(0, expected));
    }
    @Test public void mediaCreationRequiresConfirmedSuccessEvenWithHttp200() throws Exception {
        assertNull(results(1, SAVED).get(0).problem);
        assertNull(results(1, "{\"status\":{\"message\":\"Success\"},\"mediaItem\":{\"id\":\"created\"}}").get(0).problem);
        assertNotNull(results(1, "{\"status\":{\"code\":3}}").get(0).problem);
        assertTrue("It may have been saved", results(1, "{\"status\":{\"code\":0}}").get(0).uncertain);
        for (String body : new String[] {"{\"newMediaItemResults\":[]}", "{}", "not JSON", "{\"newMediaItemResults\":[1]}"}) {
            try { GooglePhotosClient.mediaResults(body, Arrays.asList("a")); fail("Unconfirmed upload accepted"); }
            catch (IOException expected) { assertNotNull(expected.getMessage()); }
        }
    }
    @Test public void oneRejectedPhotoLeavesTheOthersSaved() throws Exception {
        List<GooglePhotosClient.MediaResult> results = results(3, SAVED, "{\"status\":{\"code\":3}}", SAVED);
        assertNull(results.get(0).problem);
        assertTrue(results.get(1).problem.contains("status 3"));
        assertFalse("The next photos can still be sent", results.get(1).ends || results.get(1).uncertain);
        assertNull(results.get(2).problem);
        for (int code : new int[] {7, 8, 16}) assertTrue(results(1, "{\"status\":{\"code\":" + code + "}}").get(0).ends);
    }
    @Test public void resultsBelongToTheirTokensInAnyOrder() throws Exception {
        String rejected = "{\"uploadToken\":\"b\",\"status\":{\"code\":3}}", saved = "{\"uploadToken\":\"a\"," + SAVED.substring(1);
        List<GooglePhotosClient.MediaResult> results = results(2, rejected, saved);
        assertNull(results.get(0).problem);
        assertNotNull(results.get(1).problem);
        for (String[] answers : new String[][] {{saved, saved}, {saved, rejected.replace("\"b\"", "\"x\"")}, {saved}, {saved, rejected, SAVED}}) {
            try { results(2, answers); fail("Incomplete batch accepted"); }
            catch (IOException expected) { assertTrue(expected.getMessage().contains("incomplete")); }
        }
    }
    @Test public void httpErrorsIdentifyStageAndStatus() {
        assertTrue(GooglePhotosClient.httpMessage("Saving photo", 403).contains("Saving photo HTTP 403"));
        assertTrue(GooglePhotosClient.httpMessage("Photo upload", 401).contains("Sign-in expired"));
    }
}
