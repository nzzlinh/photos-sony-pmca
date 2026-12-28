package org.bostwickenator.googlephotos;

import com.google.api.client.util.Base64;
import java.io.DataInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;

/**
 * One phone sign-in. The camera shows link(), the page there signs in to Google and shows a code for the camera.
 * That code is useless without the verifier, which never leaves the camera (PKCE, RFC 7636).
 */
final class SignInRequest {
    static final String PAGE = "https://nzzlinh.github.io/photos-login/";
    static final String CODE_PREFIX = "PHOTOS1:";
    final String verifier, challenge, state;

    SignInRequest(String verifier, String state) {
        this.verifier = verifier;
        this.state = state;
        try {
            challenge = Base64.encodeBase64URLSafeString(
                    MessageDigest.getInstance("SHA-256").digest(verifier.getBytes("US-ASCII")));
        } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
        catch (IOException e) { throw new IllegalStateException(e); }
    }
    static SignInRequest create() throws IOException {
        // Android 2.3's own SecureRandom can start from a predictable seed; the kernel's generator does not.
        byte[] secret = new byte[32], state = new byte[8];
        DataInputStream random = new DataInputStream(new FileInputStream("/dev/urandom"));
        try {
            random.readFully(secret);
            random.readFully(state);
        } finally { random.close(); }
        return new SignInRequest(Base64.encodeBase64URLSafeString(secret), Base64.encodeBase64URLSafeString(state));
    }
    /** The part after # stays in the phone's browser and is not sent to the web server. */
    String link() { return PAGE + "#" + challenge + "." + state; }

    static boolean isCode(String text) { return text.startsWith(CODE_PREFIX); }
    /** Google's code from the phone's QR text, or null when it answers another request. */
    String code(String text) {
        String prefix = CODE_PREFIX + state + ":";
        return text.startsWith(prefix) && text.length() > prefix.length() ? text.substring(prefix.length()) : null;
    }
}
