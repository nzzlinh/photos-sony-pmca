package org.bostwickenator.googlephotos;

import java.io.IOException;
import java.net.SocketTimeoutException;
import javax.net.ssl.SSLHandshakeException;
import javax.net.ssl.SSLSocket;
import org.junit.Test;
import static org.junit.Assert.*;

public class UploadErrorsTest {
    @Test public void safeErrorsPreserveTlsAndNetworkCausesWithoutEchoingSecrets() {
        assertTrue(UploadErrors.describe(new IOException(new SSLHandshakeException("secret"))).startsWith("TLS failed"));
        assertTrue(UploadErrors.describe(new SocketTimeoutException()).contains("timed out"));
        assertTrue(UploadErrors.describe(new SecurityException()).contains("permission denied"));
        assertFalse(UploadErrors.describe(new IOException("access_token=secret")).contains("secret"));
        assertTrue(UploadErrors.describe(new IOException("TLS 1.2 unavailable on camera")).contains("relay"));
    }
    @Test public void modernProviderEnablesTls12WithoutNetworkTraffic() throws Exception {
        SSLSocket socket = (SSLSocket) TlsSupport.create().createSocket();
        try { assertArrayEquals(new String[] {"TLSv1.2"}, socket.getEnabledProtocols()); }
        finally { socket.close(); }
    }
}
