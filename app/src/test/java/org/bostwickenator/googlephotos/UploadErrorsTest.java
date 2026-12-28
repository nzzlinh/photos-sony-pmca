package org.bostwickenator.googlephotos;

import java.io.IOException;
import java.net.SocketTimeoutException;
import javax.net.ssl.SSLHandshakeException;
import org.junit.Test;
import static org.junit.Assert.*;

public class UploadErrorsTest {
    @Test public void safeErrorsPreserveTlsAndNetworkCausesWithoutEchoingSecrets() {
        assertTrue(UploadErrors.describe(new IOException(new SSLHandshakeException("secret"))).startsWith("TLS failed"));
        assertTrue(UploadErrors.describe(new SocketTimeoutException()).contains("timed out"));
        assertTrue(UploadErrors.describe(new SecurityException()).contains("permission denied"));
        assertFalse(UploadErrors.describe(new IOException("access_token=secret")).contains("secret"));
        assertFalse(UploadErrors.describe(new IOException("TLS 1.2 unavailable on camera")).contains("relay"));
    }
    @Test public void missingSignInAsksForOne() {
        assertTrue(AuthenticationManager.needsSignIn(new IOException(new AuthenticationManager.NotSignedIn())));
        assertFalse(AuthenticationManager.needsSignIn(new SocketTimeoutException()));
        assertFalse(AuthenticationManager.needsSignIn(new GooglePhotosClient.UploadFailure("Unauthorized", 401)));
    }
}
