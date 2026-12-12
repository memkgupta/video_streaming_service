package com.q4labs.event_service.workers;

import com.vsnt.common_lib.security.WebhookCallbackUrlPolicy;
import com.sun.net.httpserver.HttpServer;
import org.apache.hc.client5.http.DnsResolver;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class WebhookDeliveryClientTest {
    private final WebhookDeliveryClient client = new WebhookDeliveryClient(
            new WebhookCallbackUrlPolicy(host -> new InetAddress[] {address("93.184.216.34")}));

    @Test
    void pinnedDnsResolverReturnsOnlyTheValidatedAddresses() throws Exception {
        InetAddress validatedAddress = address("93.184.216.34");
        var callback = new WebhookCallbackUrlPolicy.ValidatedCallback(
                URI.create("https://hooks.example.test/assets"),
                "hooks.example.test", List.of(validatedAddress));
        DnsResolver resolver = WebhookDeliveryClient.pinnedDnsResolver(callback);

        assertArrayEquals(new InetAddress[] {validatedAddress}, resolver.resolve("HOOKS.EXAMPLE.TEST"));
        assertEquals("hooks.example.test", resolver.resolveCanonicalHostname("hooks.example.test"));
        assertThrows(UnknownHostException.class, () -> resolver.resolve("other.example.test"));
    }

    @Test
    void redirectResponsesAreRejectedWithoutFollowingTheLocation() throws Exception {
        AtomicInteger redirectedRequests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        server.createContext("/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location", "http://127.0.0.1:" + port + "/target");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/target", exchange -> {
            redirectedRequests.incrementAndGet();
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();

        try {
            var callback = localCallback("/redirect", port);
            assertThrows(IOException.class, () -> client.postToValidatedCallback(
                    callback, "{}", "MEDIA_PUBLISHED", "event-1", "signature"));
            assertEquals(0, redirectedRequests.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void acceptsSuccessfulCustomerEndpointResponse() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        server.createContext("/callback", exchange -> {
            requests.incrementAndGet();
            exchange.sendResponseHeaders(204, -1);
            exchange.close();
        });
        server.start();

        try {
            client.postToValidatedCallback(localCallback("/callback", port),
                    "{}", "MEDIA_PUBLISHED", "event-1", "signature");
            assertEquals(1, requests.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void oversizedResponseIsRejected() throws Exception {
        byte[] responseBody = new byte[65 * 1024];
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        int port = server.getAddress().getPort();
        server.createContext("/large", exchange -> {
            exchange.sendResponseHeaders(200, responseBody.length);
            exchange.getResponseBody().write(responseBody);
            exchange.close();
        });
        server.start();

        try {
            assertThrows(IOException.class, () -> client.postToValidatedCallback(
                    localCallback("/large", port), "{}", "MEDIA_PUBLISHED", "event-1", "signature"));
        } finally {
            server.stop(0);
        }
    }

    private static WebhookCallbackUrlPolicy.ValidatedCallback localCallback(String path, int port)
            throws UnknownHostException {
        return new WebhookCallbackUrlPolicy.ValidatedCallback(
                URI.create("http://127.0.0.1:" + port + path),
                "127.0.0.1", List.of(InetAddress.getByName("127.0.0.1")));
    }

    private static InetAddress address(String value) {
        try {
            return InetAddress.getByName(value);
        } catch (UnknownHostException e) {
            throw new AssertionError(e);
        }
    }
}
