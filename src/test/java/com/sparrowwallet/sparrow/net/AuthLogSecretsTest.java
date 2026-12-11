package com.sparrowwallet.sparrow.net;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.sparrowwallet.drongo.Network;
import com.sparrowwallet.drongo.policy.PolicyType;
import com.sparrowwallet.drongo.protocol.Bech32;
import com.sparrowwallet.drongo.protocol.ScriptType;
import com.sparrowwallet.drongo.wallet.DeterministicSeed;
import com.sparrowwallet.drongo.wallet.Keystore;
import com.sparrowwallet.drongo.wallet.Wallet;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import com.sparrowwallet.sparrow.AppServices;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.net.Socket;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Auth47 and LNURL-auth must not write what proves the login to the log, where it would travel with a bug report: the Auth47
 * response carries a signature anyone could replay to the callback, and the LNURL-auth callback URL carries the signature and
 * the linking key. From Shrike's #105 (846950b7).
 */
public class AuthLogSecretsTest {
    private static final String K1 = "000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f";

    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();
    private Level rootLevel;

    //Runs at debug the way --level DEBUG does, by raising the root logger
    @BeforeEach
    public void captureLogs() {
        appender.start();
        rootLevel = root().getLevel();
        root().setLevel(Level.DEBUG);
        root().addAppender(appender);
    }

    @AfterEach
    public void releaseLogs() {
        root().detachAppender(appender);
        root().setLevel(rootLevel);
        Network.set(null);
    }

    @Test
    public void theAuth47ResponseIsNotLogged() throws Exception {
        String secret = "signed-response-marker";
        Auth47 auth47 = new Auth47(new URI("auth47://nonce?c=https://127.0.0.1:" + closedPort() + "/auth&r=example"));
        Method send = Auth47.class.getDeclaredMethod("send", String.class);
        send.setAccessible(true);
        InvocationTargetException thrown = assertThrows(InvocationTargetException.class, () -> send.invoke(auth47, "{\"signature\":\"" + secret + "\"}"));

        assertTrue(appender.list.stream().anyMatch(event -> event.getFormattedMessage().startsWith("Sending")), "the send is still logged");
        assertNoSecret(secret, thrown.getCause());
    }

    @Test
    public void theLnurlAuthSignatureAndLinkingKeyAreNotLogged() throws Exception {
        Network.set(Network.MAINNET);
        Wallet wallet = new Wallet();
        wallet.setPolicyType(PolicyType.SINGLE_HD);
        wallet.setScriptType(ScriptType.P2WPKH);
        DeterministicSeed seed = new DeterministicSeed("absent essay fox snake vast pumpkin height crouch silent bulb excuse razor", "", 0, DeterministicSeed.Type.BIP39);
        wallet.getKeystores().add(Keystore.fromSeed(seed, PolicyType.SINGLE_HD, ScriptType.P2WPKH.getDefaultDerivation()));

        String url = "https://127.0.0.1:" + closedPort() + "/lnurl-auth?tag=login&k1=" + K1;
        byte[] urlBytes = url.getBytes(StandardCharsets.UTF_8);
        LnurlAuth lnurlAuth = new LnurlAuth(new URI("lightning:" + Bech32.encode("lnurl", Bech32.Encoding.BECH32, Bech32.convertBits(urlBytes, 0, urlBytes.length, 8, 5, true))));
        Exception thrown = assertThrows(Exception.class, () -> lnurlAuth.sendResponse(wallet));

        assertTrue(appender.list.stream().anyMatch(event -> event.getFormattedMessage().startsWith("Sending")), "the send is still logged");
        assertNoSecret("sig=", thrown);
        assertNoSecret("key=", thrown);
    }

    /**
     * The two tests above fail at connect, so nothing past that is logged. This one completes a request the way LNURL-auth
     * sends its callback (requestJson on the app's HTTP client), against a local server that answers, so the request is
     * built, written and read back with every logger on the way at DEBUG. Jetty's HttpGenerator logs the request line,
     * query and all, at DEBUG.
     */
    @Test
    public void aCompletedCallbackRequestDoesNotLogItsQuery() throws Exception {
        String sig = "3045022100sigmarker";
        String key = "02keymarker";
        try(ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            CompletableFuture<String> requestLine = CompletableFuture.supplyAsync(() -> answerOnce(server));
            String callback = "http://127.0.0.1:" + server.getLocalPort() + "/lnurl-auth?tag=login&k1=" + K1 + "&sig=" + sig + "&key=" + key;

            Map<?, ?> result = AppServices.getHttpClientService().requestJson(callback, Map.class, null);
            assertEquals("OK", result.get("status"));
            assertTrue(requestLine.get(10, TimeUnit.SECONDS).contains(sig), "the request reached the server with its query");
        }

        for(ILoggingEvent event : appender.list) {
            String message = event.getFormattedMessage();
            assertFalse(message.contains(sig) || message.contains(key), event.getLoggerName() + ": " + message);
        }
    }

    private static String answerOnce(ServerSocket server) {
        try(Socket socket = server.accept()) {
            BufferedReader reader = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.ISO_8859_1));
            String requestLine = reader.readLine();
            String line;
            while((line = reader.readLine()) != null && !line.isEmpty()) {
                //headers
            }

            byte[] body = "{\"status\":\"OK\"}".getBytes(StandardCharsets.UTF_8);
            OutputStream out = socket.getOutputStream();
            out.write(("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + body.length
                    + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.ISO_8859_1));
            out.write(body);
            out.flush();
            return requestLine;
        } catch(Exception e) {
            throw new RuntimeException(e);
        }
    }

    private void assertNoSecret(String secret, Throwable thrown) {
        for(ILoggingEvent event : appender.list) {
            assertFalse(event.getFormattedMessage().contains(secret), event.getFormattedMessage());
        }

        StringWriter trace = new StringWriter();
        thrown.printStackTrace(new PrintWriter(trace));
        assertFalse(trace.toString().contains(secret), "the failure the caller logs carries it: " + trace);
    }

    private static Logger root() {
        return (Logger)LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
    }

    private static int closedPort() throws Exception {
        try(ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }
}
