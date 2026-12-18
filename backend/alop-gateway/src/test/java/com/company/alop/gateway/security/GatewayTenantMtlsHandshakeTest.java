package com.company.alop.gateway.security;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsExchange;
import com.sun.net.httpserver.HttpsParameters;
import com.sun.net.httpserver.HttpsServer;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.TrustManagerFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.ssl.DefaultSslBundleRegistry;
import org.springframework.boot.ssl.SslBundle;
import org.springframework.boot.ssl.SslStoreBundle;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Repeatable real HTTPS/mTLS handshake verification for Gateway-to-Tenant live admission
 * using ephemeral JDK keytool certificates against HttpsServer(needClientAuth=true).
 */
class GatewayTenantMtlsHandshakeTest {
    private static final String PASSWORD = "changeit-ephemeral";

    @Test
    void completesRealMtlsTenantAdmissionHandshakeAndRejectsClientWithoutTrustedCertificate(@TempDir Path dir)
            throws Exception {
        Path caStore = dir.resolve("ca.p12");
        Path caCert = dir.resolve("ca.cer");
        Path serverStore = dir.resolve("server.p12");
        Path serverCsr = dir.resolve("server.csr");
        Path serverCert = dir.resolve("server.cer");
        Path clientStore = dir.resolve("client.p12");
        Path clientCsr = dir.resolve("client.csr");
        Path clientCert = dir.resolve("client.cer");
        Path trustStore = dir.resolve("trust.p12");

        keytool("-genkeypair", "-alias", "ca", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=alop-tenant-test-ca", "-ext", "bc:c=ca:true",
                "-keystore", caStore.toString(), "-storetype", "PKCS12",
                "-storepass", PASSWORD, "-keypass", PASSWORD, "-validity", "2");
        keytool("-exportcert", "-alias", "ca", "-rfc", "-file", caCert.toString(),
                "-keystore", caStore.toString(), "-storepass", PASSWORD);
        keytool("-importcert", "-alias", "ca", "-noprompt", "-file", caCert.toString(),
                "-keystore", trustStore.toString(), "-storetype", "PKCS12", "-storepass", PASSWORD);

        keytool("-genkeypair", "-alias", "server", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=localhost",
                "-keystore", serverStore.toString(), "-storetype", "PKCS12",
                "-storepass", PASSWORD, "-keypass", PASSWORD, "-validity", "2");
        keytool("-certreq", "-alias", "server", "-file", serverCsr.toString(),
                "-keystore", serverStore.toString(), "-storepass", PASSWORD);
        keytool("-gencert", "-alias", "ca", "-infile", serverCsr.toString(), "-outfile", serverCert.toString(),
                "-ext", "san=dns:localhost,ip:127.0.0.1", "-ext", "eku=serverAuth",
                "-keystore", caStore.toString(), "-storepass", PASSWORD, "-validity", "2");
        keytool("-importcert", "-alias", "ca", "-noprompt", "-file", caCert.toString(),
                "-keystore", serverStore.toString(), "-storepass", PASSWORD);
        keytool("-importcert", "-alias", "server", "-noprompt", "-file", serverCert.toString(),
                "-keystore", serverStore.toString(), "-storepass", PASSWORD);

        keytool("-genkeypair", "-alias", "client", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=alop-gateway",
                "-keystore", clientStore.toString(), "-storetype", "PKCS12",
                "-storepass", PASSWORD, "-keypass", PASSWORD, "-validity", "2");
        keytool("-certreq", "-alias", "client", "-file", clientCsr.toString(),
                "-keystore", clientStore.toString(), "-storepass", PASSWORD);
        keytool("-gencert", "-alias", "ca", "-infile", clientCsr.toString(), "-outfile", clientCert.toString(),
                "-ext", "eku=clientAuth",
                "-keystore", caStore.toString(), "-storepass", PASSWORD, "-validity", "2");
        keytool("-importcert", "-alias", "ca", "-noprompt", "-file", caCert.toString(),
                "-keystore", clientStore.toString(), "-storepass", PASSWORD);
        keytool("-importcert", "-alias", "client", "-noprompt", "-file", clientCert.toString(),
                "-keystore", clientStore.toString(), "-storepass", PASSWORD);

        KeyStore serverKs = loadPkcs12(serverStore);
        KeyStore trustKs = loadPkcs12(trustStore);
        KeyStore clientKs = loadPkcs12(clientStore);

        SSLContext serverSsl = sslContext(serverKs, trustKs);
        HttpsServer server = HttpsServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.setHttpsConfigurator(new HttpsConfigurator(serverSsl) {
            @Override
            public void configure(HttpsParameters params) {
                SSLParameters sslParams = getSSLContext().getDefaultSSLParameters();
                sslParams.setNeedClientAuth(true);
                params.setSSLParameters(sslParams);
            }
        });

        AtomicInteger handlerCalls = new AtomicInteger();
        AtomicReference<String> observedPath = new AtomicReference<>();
        AtomicReference<String> observedAuth = new AtomicReference<>();
        AtomicReference<String> observedTenant = new AtomicReference<>();
        AtomicReference<String> observedPrincipal = new AtomicReference<>();

        server.createContext("/internal/tenant/v1/admission/verify", exchange -> {
            handlerCalls.incrementAndGet();
            HttpsExchange https = (HttpsExchange) exchange;
            observedPath.set(exchange.getRequestURI().getPath());
            observedAuth.set(exchange.getRequestHeaders().getFirst("Authorization"));
            observedTenant.set(exchange.getRequestHeaders().getFirst("X-Selected-Tenant-Id"));
            observedPrincipal.set(https.getSSLSession().getPeerPrincipal().getName());
            byte[] response = "{\"tenantId\":100,\"status\":\"ACTIVE\",\"acceptsBusinessTraffic\":true}"
                    .getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, response.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(response);
            }
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            GatewayTenantSecurityConfiguration config = new GatewayTenantSecurityConfiguration();

            TenantAdmissionClientProperties props = new TenantAdmissionClientProperties();
            props.setBaseUrl(URI.create("https://127.0.0.1:" + port));
            props.setSslBundle("gateway-tenant-mtls");
            props.setVerifyTimeout(Duration.ofSeconds(2));
            props.setMaxInFlight(16);

            DefaultSslBundleRegistry registry = new DefaultSslBundleRegistry();
            registry.registerBundle("gateway-tenant-mtls",
                    SslBundle.of(SslStoreBundle.of(clientKs, PASSWORD, trustKs)));
            registry.registerBundle("no-client-cert",
                    SslBundle.of(SslStoreBundle.of(null, null, trustKs)));

            WebClient mtlsClient = config.tenantAdmissionWebClient(props, registry);
            TenantAdmissionClient admissionClient = new TenantAdmissionClient(
                    mtlsClient, props.getVerifyTimeout(), props.getMaxInFlight());

            assertDoesNotThrow(() -> admissionClient.verifyActive(100L).block());
            assertEquals(1, handlerCalls.get());
            assertEquals("/internal/tenant/v1/admission/verify", observedPath.get());
            assertEquals("100", observedTenant.get());
            assertNull(observedAuth.get(), "Tenant admission must not transmit user Authorization header");
            assertEquals("CN=alop-gateway", observedPrincipal.get());

            // Negative case: client without client certificate fails TLS handshake before reaching handler.
            TenantAdmissionClientProperties anonProps = new TenantAdmissionClientProperties();
            anonProps.setBaseUrl(URI.create("https://127.0.0.1:" + port));
            anonProps.setSslBundle("no-client-cert");
            anonProps.setVerifyTimeout(Duration.ofSeconds(2));
            anonProps.setMaxInFlight(16);
            TenantAdmissionClient anonClient = new TenantAdmissionClient(
                    config.tenantAdmissionWebClient(anonProps, registry),
                    anonProps.getVerifyTimeout(), anonProps.getMaxInFlight());
            assertThrows(GatewayTenantUnavailableException.class, () -> anonClient.verifyActive(100L).block());
            assertEquals(1, handlerCalls.get(), "Failed mTLS handshake must never reach HTTP handler");
        } finally {
            server.stop(0);
        }
    }

    private static void keytool(String... args) throws Exception {
        Path keytoolExe = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").toLowerCase().contains("win") ? "keytool.exe" : "keytool");
        String[] cmd = new String[args.length + 1];
        cmd[0] = keytoolExe.toString();
        System.arraycopy(args, 0, cmd, 1, args.length);
        Process proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String output = new String(proc.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = proc.waitFor();
        assertEquals(0, exit, "keytool failed: " + output);
    }

    private static KeyStore loadPkcs12(Path path) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(path)) {
            ks.load(in, PASSWORD.toCharArray());
        }
        return ks;
    }

    private static SSLContext sslContext(KeyStore keyStore, KeyStore trustStore) throws Exception {
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, PASSWORD.toCharArray());
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trustStore);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(kmf.getKeyManagers(), tmf.getTrustManagers(), null);
        return ctx;
    }
}
