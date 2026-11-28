package space.galaxyone.sessioncam.api

import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.Socket
import java.security.KeyStore
import java.security.Security
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLServerSocket
import kotlin.concurrent.thread

/** Pairing against a local server that, like the camera, offers only TLS 1.0 and a self-signed certificate. */
class CameraTlsTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun talksToATls10Server() {
        // This test JVM only: allow the old protocol so the stand-in server can offer it.
        Security.setProperty("jdk.tls.disabledAlgorithms", "")

        val file = File(folder.root, "camera.p12")
        val password = "test-only"
        val keytool = File(System.getProperty("java.home"), "bin/keytool").path
        val made = ProcessBuilder(
            keytool, "-genkeypair", "-keyalg", "RSA", "-keysize", "2048", "-dname", "CN=camera", "-validity", "2",
            "-storetype", "PKCS12", "-keystore", file.path, "-storepass", password, "-alias", "camera",
        ).inheritIO().start().waitFor()
        assertEquals(0, made)

        val keys = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, password.toCharArray()) } }
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm())
            .apply { init(keys, password.toCharArray()) }
        val context = SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }

        (context.serverSocketFactory.createServerSocket(0) as SSLServerSocket).use { server ->
            server.enabledProtocols = arrayOf("TLSv1")
            server.enabledCipherSuites = arrayOf("TLS_RSA_WITH_AES_256_CBC_SHA") // what the camera negotiates
            server.soTimeout = 10_000
            var request = ""
            val serving = thread {
                server.accept().use { socket ->
                    request = socket.getInputStream().bufferedReader().readLine()
                    socket.getOutputStream().apply { write("HTTP/1.1 200 OK\r\n\r\n".toByteArray()); flush() }
                }
            }
            Socket("127.0.0.1", server.localPort).use { socket ->
                socket.soTimeout = 10_000
                assertEquals("HTTP/1.1 200 OK", CameraTls.get(socket, "10.5.5.9", "/gpPair?c=start&pin=1234&mode=0"))
            }
            serving.join(10_000)
            assertEquals("GET /gpPair?c=start&pin=1234&mode=0 HTTP/1.1", request)
        }
    }
}
