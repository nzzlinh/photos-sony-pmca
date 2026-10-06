package org.bostwickenator.googlephotos;

import com.google.api.client.auth.oauth2.TokenResponseException;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import javax.net.ssl.SSLException;

/** Safe messages: never echo OAuth responses, tokens or arbitrary exception bodies. */
final class UploadErrors {
    static String describe(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof GooglePhotosClient.UploadFailure) return cause.getMessage();
            if (cause instanceof TokenResponseException) {
                TokenResponseException oauth = (TokenResponseException) cause;
                String reason = oauth.getDetails() == null ? "" : oauth.getDetails().getError();
                if ("invalid_grant".equals(reason)) return "Sign-in expired or revoked. Sign in again.";
                if ("invalid_client".equals(reason)) return "OAuth client rejected. Check client configuration.";
                return "Google sign-in rejected (HTTP " + oauth.getStatusCode() + ").";
            }
            if (cause.getMessage() != null && cause.getMessage().startsWith("TLS 1.2 unavailable"))
                return "TLS 1.2 unavailable. This camera needs a modern HTTPS relay.";
            if (cause instanceof SSLException) return "TLS failed. Check camera date, certificates and TLS support.";
            if (cause instanceof UnknownHostException) return "DNS failed. Check Wi-Fi and internet access.";
            if (cause instanceof SocketTimeoutException) return "Connection timed out. Check Wi-Fi and retry.";
            if (cause instanceof ConnectException) return "Server unreachable. Check Wi-Fi and internet access.";
            if (cause instanceof SecurityException) return "Network or storage permission denied.";
        }
        return "Request failed (" + error.getClass().getSimpleName() + "). See PRIVATE/STG/LOG.TXT.";
    }
}
