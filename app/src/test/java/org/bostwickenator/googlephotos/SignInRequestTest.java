package org.bostwickenator.googlephotos;

import com.google.zxing.common.BitMatrix;
import org.junit.Test;
import static org.junit.Assert.*;

public class SignInRequestTest {
    @Test public void challengeMatchesTheStandardExample() {
        // RFC 7636, appendix B.
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
                new SignInRequest("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk", "state").challenge);
    }
    @Test public void requestsAreUniqueAndFitTheSignInPage() throws Exception {
        SignInRequest request = SignInRequest.create(), other = SignInRequest.create();
        assertNotEquals(request.verifier, other.verifier);
        assertNotEquals(request.state, other.state);
        assertTrue(request.link().matches("https://nzzlinh\\.github\\.io/photos-login/#[\\w-]{43}\\.[\\w-]{11}"));
        assertFalse("the secret must stay on the camera", request.link().contains(request.verifier));
    }
    @Test public void onlyTheAnswerToThisRequestIsAccepted() throws Exception {
        SignInRequest request = SignInRequest.create(), other = SignInRequest.create();
        assertEquals("4/0Ab_c-d", request.code("PHOTOS1:" + request.state + ":4/0Ab_c-d"));
        assertNull(request.code("PHOTOS1:" + other.state + ":4/0Ab_c-d"));
        assertNull(request.code("PHOTOS1:" + request.state + ":"));
        assertNull(request.code(request.link()));
        assertTrue(SignInRequest.isCode("PHOTOS1:" + other.state + ":x"));
        assertFalse(SignInRequest.isCode(request.link()));
    }
    @Test public void linkOnTheCameraScreenIsReadableEvenWhenSlightlyStretched() throws Exception {
        String link = SignInRequest.create().link();
        BitMatrix code = QrCodeView.encode(link);
        assertTrue("modules must stay large on a 640x480 screen: " + code.getWidth(), code.getWidth() <= 45);
        int width = code.getWidth() * 7, height = code.getHeight() * 8;
        byte[] luminance = new byte[width * height];
        for (int y = 0; y < height; y++) for (int x = 0; x < width; x++)
            luminance[y * width + x] = (byte) (code.get(x / 7, y / 8) ? 0 : 255);
        assertEquals(link, QrReader.decode(luminance, width, height));
    }
}
