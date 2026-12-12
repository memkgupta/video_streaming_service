package com.q4labs.event_service.workers;

import com.vsnt.common_lib.security.WebhookCallbackUrlPolicy;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManager;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.client5.http.classic.methods.HttpPost;
import org.apache.hc.core5.http.ContentType;
import org.apache.hc.core5.http.HttpEntity;
import org.apache.hc.core5.http.io.entity.StringEntity;
import org.apache.hc.core5.util.Timeout;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

@Component
public class WebhookDeliveryClient {
    private static final Timeout CONNECT_TIMEOUT = Timeout.ofSeconds(5);
    private static final Timeout RESPONSE_TIMEOUT = Timeout.ofSeconds(15);
    private static final Timeout CONNECTION_REQUEST_TIMEOUT = Timeout.ofSeconds(2);
    private static final long TOTAL_TIMEOUT_SECONDS = 25;
    private static final int MAX_RESPONSE_BYTES = 64 * 1024;
    private static final ScheduledThreadPoolExecutor TIMEOUT_WATCHDOG =
            new ScheduledThreadPoolExecutor(1, task -> {
                Thread thread = new Thread(task, "webhook-delivery-timeout");
                thread.setDaemon(true);
                return thread;
            });

    static {
        TIMEOUT_WATCHDOG.setRemoveOnCancelPolicy(true);
    }

    private final WebhookCallbackUrlPolicy callbackUrlPolicy;

    public WebhookDeliveryClient(WebhookCallbackUrlPolicy callbackUrlPolicy) {
        this.callbackUrlPolicy = callbackUrlPolicy;
    }

    public void post(String callbackUrl,
                     String body,
                     String eventType,
                     String eventId,
                     String signature) throws IOException {
        WebhookCallbackUrlPolicy.ValidatedCallback callback =
                callbackUrlPolicy.validateAndResolve(callbackUrl);
        postToValidatedCallback(callback, body, eventType, eventId, signature);
    }

    void postToValidatedCallback(WebhookCallbackUrlPolicy.ValidatedCallback callback,
                                 String body,
                                 String eventType,
                                 String eventId,
                                 String signature) throws IOException {
        DnsResolver pinnedDnsResolver = pinnedDnsResolver(callback);
        ConnectionConfig connectionConfig = ConnectionConfig.custom()
                .setConnectTimeout(CONNECT_TIMEOUT)
                .build();
        PoolingHttpClientConnectionManager connectionManager =
                PoolingHttpClientConnectionManagerBuilder.create()
                        .setDnsResolver(pinnedDnsResolver)
                        .setDefaultConnectionConfig(connectionConfig)
                        .setMaxConnTotal(1)
                        .setMaxConnPerRoute(1)
                        .build();
        RequestConfig requestConfig = RequestConfig.custom()
                .setConnectionRequestTimeout(CONNECTION_REQUEST_TIMEOUT)
                .setResponseTimeout(RESPONSE_TIMEOUT)
                .build();

        HttpPost request = new HttpPost(callback.uri());
        request.setHeader("Content-Type", ContentType.APPLICATION_JSON.getMimeType());
        request.setHeader("X-Event-Type", eventType);
        request.setHeader("X-Event-Id", eventId);
        request.setHeader("X-Webhook-Signature", "sha256=" + signature);
        request.setEntity(new StringEntity(
                body, ContentType.APPLICATION_JSON.withCharset(StandardCharsets.UTF_8)));

        try (CloseableHttpClient client = HttpClients.custom()
                .setConnectionManager(connectionManager)
                .setDefaultRequestConfig(requestConfig)
                .disableRedirectHandling()
                .disableAutomaticRetries()
                .build()) {
            ScheduledFuture<?> deadline = TIMEOUT_WATCHDOG.schedule(
                    () -> closeQuietly(client), TOTAL_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            try {
                client.execute(request, response -> {
                    consumeBoundedResponse(response.getEntity());
                    int status = response.getCode();
                    if (status >= 300 && status < 400) {
                        throw new IOException("Webhook redirects are not accepted");
                    }
                    if (status < 200 || status >= 300) {
                        throw new IOException("Webhook returned HTTP status " + status);
                    }
                    return null;
                });
            } finally {
                deadline.cancel(false);
            }
        }
    }

    private static void closeQuietly(CloseableHttpClient client) {
        try {
            client.close();
        } catch (IOException ignored) {
            // Closing the client is only used to enforce the request deadline.
        }
    }

    static DnsResolver pinnedDnsResolver(WebhookCallbackUrlPolicy.ValidatedCallback callback) {
        String expectedHost = normalizeHost(callback.host());
        InetAddress[] pinnedAddresses = callback.addresses().toArray(InetAddress[]::new);
        return new DnsResolver() {
            @Override
            public InetAddress[] resolve(String host) throws UnknownHostException {
                if (!expectedHost.equals(normalizeHost(host))) {
                    throw new UnknownHostException("Unexpected webhook host");
                }
                return pinnedAddresses.clone();
            }

            @Override
            public String resolveCanonicalHostname(String host) throws UnknownHostException {
                if (!expectedHost.equals(normalizeHost(host))) {
                    throw new UnknownHostException("Unexpected webhook host");
                }
                return expectedHost;
            }
        };
    }

    private static String normalizeHost(String host) {
        String normalized = host.toLowerCase(Locale.ROOT);
        if (normalized.startsWith("[") && normalized.endsWith("]")) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        if (normalized.endsWith(".")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private static void consumeBoundedResponse(HttpEntity entity) throws IOException {
        if (entity == null) {
            return;
        }
        try (InputStream responseBody = entity.getContent()) {
            byte[] buffer = new byte[8192];
            int total = 0;
            int count;
            while ((count = responseBody.read(buffer)) != -1) {
                total += count;
                if (total > MAX_RESPONSE_BYTES) {
                    throw new IOException("Webhook response exceeded the allowed size");
                }
            }
        }
    }
}
