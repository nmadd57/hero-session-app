package space.galaxyone.sessioncam.api;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

import org.bouncycastle.tls.CipherSuite;
import org.bouncycastle.tls.DefaultTlsClient;
import org.bouncycastle.tls.ProtocolVersion;
import org.bouncycastle.tls.ServerOnlyTlsAuthentication;
import org.bouncycastle.tls.TlsAuthentication;
import org.bouncycastle.tls.TlsClientProtocol;
import org.bouncycastle.tls.TlsServerCertificate;
import org.bouncycastle.tls.crypto.impl.bc.BcTlsCrypto;

/**
 * One HTTPS GET to the camera, used only for pairing.
 *
 * The camera needs a TLS version that Android's own TLS library no longer offers on newer
 * releases, whatever the app's target SDK, so this uses Bouncy Castle's. It also accepts the
 * camera's unverifiable certificate. Don't use it for anything but the camera.
 */
public final class CameraTls {
    private CameraTls() {}

    /** Sends the request over an already connected socket and returns the HTTP status line. */
    public static String get(Socket socket, String host, String path) throws IOException {
        TlsClientProtocol protocol = new TlsClientProtocol(socket.getInputStream(), socket.getOutputStream());
        protocol.connect(new CameraClient());
        try {
            String request = "GET " + path + " HTTP/1.1\r\nHost: " + host + "\r\nConnection: close\r\n\r\n";
            protocol.getOutputStream().write(request.getBytes(StandardCharsets.US_ASCII));
            protocol.getOutputStream().flush();
            return readLine(protocol.getInputStream());
        } finally {
            try {
                protocol.close();
            } catch (IOException ignored) {
                // The reply has been read; a rough close doesn't matter.
            }
        }
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream();
        for (int b = in.read(); b != -1 && b != '\n' && line.size() < 1024; b = in.read()) {
            if (b != '\r') line.write(b);
        }
        if (line.size() == 0) throw new IOException("No reply to pairing request");
        return new String(line.toByteArray(), StandardCharsets.US_ASCII);
    }

    private static final class CameraClient extends DefaultTlsClient {
        CameraClient() {
            super(new BcTlsCrypto(new SecureRandom()));
        }

        @Override
        protected ProtocolVersion[] getSupportedVersions() {
            return ProtocolVersion.TLSv12.downTo(ProtocolVersion.TLSv10);
        }

        @Override
        protected int[] getSupportedCipherSuites() {
            return new int[] {
                CipherSuite.TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256,
                CipherSuite.TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA,
                CipherSuite.TLS_ECDHE_RSA_WITH_AES_256_CBC_SHA,
                CipherSuite.TLS_RSA_WITH_AES_128_GCM_SHA256,
                CipherSuite.TLS_RSA_WITH_AES_128_CBC_SHA256,
                CipherSuite.TLS_RSA_WITH_AES_128_CBC_SHA,
                CipherSuite.TLS_RSA_WITH_AES_256_CBC_SHA,
                CipherSuite.TLS_RSA_WITH_3DES_EDE_CBC_SHA,
            };
        }

        // Old embedded servers lack these later protections.
        @Override
        public boolean requiresExtendedMasterSecret() {
            return false;
        }

        @Override
        public void notifySecureRenegotiation(boolean secureRenegotiation) {
        }

        @Override
        public TlsAuthentication getAuthentication() {
            return new ServerOnlyTlsAuthentication() {
                @Override
                public void notifyServerCertificate(TlsServerCertificate certificate) {
                }
            };
        }
    }
}
