package org.bostwickenator.googlephotos;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.security.GeneralSecurityException;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/** Enables modern TLS when the device supports it; keeps normal certificate verification. */
final class TlsSupport extends SSLSocketFactory {
    private final SSLSocketFactory delegate;
    private TlsSupport(SSLSocketFactory factory) { delegate = factory; }
    static SSLSocketFactory create() throws IOException {
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, null, null);
            TlsSupport factory = new TlsSupport(context.getSocketFactory());
            Socket probe = factory.configure(factory.delegate.createSocket());
            probe.close();
            return factory;
        } catch (GeneralSecurityException e) { throw new IOException("TLS provider initialization failed"); }
    }
    private Socket configure(Socket socket) throws IOException {
        SSLSocket ssl = (SSLSocket) socket;
        for (String protocol : ssl.getSupportedProtocols()) {
            if ("TLSv1.2".equals(protocol)) {
                ssl.setEnabledProtocols(new String[] {"TLSv1.2"});
                return ssl;
            }
        }
        ssl.close();
        throw new IOException("TLS 1.2 unavailable on camera; a modern HTTPS relay is required.");
    }
    @Override public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }
    @Override public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }
    @Override public Socket createSocket() throws IOException { return configure(delegate.createSocket()); }
    @Override public Socket createSocket(Socket s, String host, int port, boolean close) throws IOException {
        return configure(delegate.createSocket(s, host, port, close));
    }
    @Override public Socket createSocket(String host, int port) throws IOException { return configure(delegate.createSocket(host, port)); }
    @Override public Socket createSocket(String host, int port, InetAddress local, int localPort) throws IOException {
        return configure(delegate.createSocket(host, port, local, localPort));
    }
    @Override public Socket createSocket(InetAddress host, int port) throws IOException { return configure(delegate.createSocket(host, port)); }
    @Override public Socket createSocket(InetAddress host, int port, InetAddress local, int localPort) throws IOException {
        return configure(delegate.createSocket(host, port, local, localPort));
    }
}
