package org.bostwickenator.googlephotos;

import com.github.ma1co.pmcademo.app.Logger;
import com.google.api.client.auth.oauth2.AuthorizationCodeTokenRequest;
import com.google.api.client.auth.oauth2.BearerToken;
import com.google.api.client.auth.oauth2.ClientParametersAuthentication;
import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.auth.oauth2.CredentialStoreRefreshListener;
import com.google.api.client.auth.oauth2.TokenResponse;
import com.google.api.client.auth.oauth2.TokenResponseException;
import com.google.api.client.extensions.android.http.AndroidHttp;
import com.google.api.client.http.GenericUrl;
import com.google.api.client.http.HttpTransport;
import com.google.api.client.json.jackson2.JacksonFactory;
import com.wuman.android.auth.oauth2.store.FileCredentialStore;
import java.io.File;
import java.io.IOException;

import static org.bostwickenator.googlephotos.AuthCreds.CLIENT_ID;
import static org.bostwickenator.googlephotos.AuthCreds.CLIENT_SECRET;

/** Google sign-in saved in C.DAT. Codes and tokens are never logged. */
final class AuthenticationManager {
    private static final String TOKEN_URL = "https://www.googleapis.com/oauth2/v4/token";
    private static final String USER = "";
    private static GooglePhotosClient client;
    private static volatile Boolean saved;

    static class NotSignedIn extends GooglePhotosClient.UploadFailure {
        NotSignedIn() { super("Sign in to Google Photos first."); }
    }

    /** Whether a sign-in is saved; Google may still have revoked it. Never waits for a running request. */
    static boolean signedIn() {
        if (saved == null) {
            try { saved = load() != null; }
            catch (IOException e) { saved = false; }
        }
        return saved;
    }
    static synchronized GooglePhotosClient authorize() throws IOException {
        if (client != null) {
            client.refreshAuthorization();
            return client;
        }
        Credential credential = load();
        if (credential == null) throw new NotSignedIn();
        credential.refreshToken();
        client = new GooglePhotosClient(credential);
        return client;
    }
    /** Trades the phone's code for a lasting sign-in, replacing any earlier one only on success. */
    static synchronized void exchange(SignInRequest request, String code) throws IOException {
        TokenResponse response = new AuthorizationCodeTokenRequest(transport(), new JacksonFactory(),
                new GenericUrl(TOKEN_URL), code).setRedirectUri(SignInRequest.PAGE).setClientAuthentication(identity())
                .set("code_verifier", request.verifier).execute();
        if (response.getRefreshToken() == null) throw new IOException("No refresh token");
        FileCredentialStore store = store();
        Credential credential = credential(store).setFromTokenResponse(response);
        store.store(USER, credential);
        client = new GooglePhotosClient(credential);
        saved = true;
        Logger.info("Sign-in: saved");
    }
    static synchronized void signOut() throws IOException {
        FileCredentialStore store = store();
        store.delete(USER, credential(store));
        client = null;
        saved = false;
        Logger.info("Sign-in: removed");
    }
    /** Handles a failed request. True when only a new sign-in can help. */
    static synchronized boolean needsSignIn(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof NotSignedIn) return true;
            if (isRevoked(cause)) {
                try { signOut(); }
                catch (IOException e) { Logger.error("Sign-in: unable to remove the rejected sign-in"); }
                return true;
            }
            // Renew the access token on the next attempt; a revoked sign-in then shows as such.
            if (cause instanceof GooglePhotosClient.UploadFailure
                    && ((GooglePhotosClient.UploadFailure) cause).httpCode == 401) client = null;
        }
        return false;
    }
    /** Expired, revoked, already used, or issued to another version's OAuth client. */
    static boolean isRevoked(Throwable error) {
        if (!(error instanceof TokenResponseException) || ((TokenResponseException) error).getDetails() == null) return false;
        String reason = ((TokenResponseException) error).getDetails().getError();
        return "invalid_grant".equals(reason) || "unauthorized_client".equals(reason);
    }

    private static HttpTransport transport() { return AndroidHttp.newCompatibleTransport(); }
    private static ClientParametersAuthentication identity() {
        return new ClientParametersAuthentication(CLIENT_ID, CLIENT_SECRET);
    }
    private static FileCredentialStore store() throws IOException {
        File file = FileGetter.getFile("C.DAT");
        try { return new FileCredentialStore(file, new JacksonFactory()); }
        catch (IOException unreadable) {
            // An empty or damaged file holds no sign-in and would block every new one.
            if (!file.delete()) throw unreadable;
            return new FileCredentialStore(file, new JacksonFactory());
        }
    }
    private static Credential credential(FileCredentialStore store) {
        return new Credential.Builder(BearerToken.authorizationHeaderAccessMethod()).setTransport(transport())
                .setJsonFactory(new JacksonFactory()).setTokenServerUrl(new GenericUrl(TOKEN_URL))
                .setClientAuthentication(identity())
                .addRefreshListener(new CredentialStoreRefreshListener(USER, store)).build();
    }
    private static Credential load() throws IOException {
        if (!FileGetter.getFile("C.DAT").isFile()) return null;
        FileCredentialStore store = new FileCredentialStore(FileGetter.getFile("C.DAT"), new JacksonFactory());
        Credential credential = credential(store);
        return store.load(USER, credential) && credential.getRefreshToken() != null ? credential : null;
    }
    private AuthenticationManager() {}
}
