package com.vsnt.common_lib.security;

import java.net.IDN;
import java.net.Inet4Address;
import java.net.Inet6Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Shared validation for customer-configured webhook callback URLs. */
public final class WebhookCallbackUrlPolicy {
    private static final int MAX_URL_LENGTH = 2048;
    private static final int HTTPS_PORT = 443;
    private static final long DNS_TIMEOUT_SECONDS = 5;
    private static final ThreadPoolExecutor DNS_LOOKUPS = new ThreadPoolExecutor(
            4, 4, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(64),
            daemonThreadFactory(), new ThreadPoolExecutor.AbortPolicy());

    // Conservative IANA special-purpose IPv4 ranges. Some individually
    // globally-reachable exceptions within these ranges are intentionally
    // rejected rather than risking access to special-use destinations.
    private static final List<Cidr> NON_PUBLIC_IPV4 = cidrs(
            "0.0.0.0/8",
            "10.0.0.0/8",
            "100.64.0.0/10",
            "127.0.0.0/8",
            "169.254.0.0/16",
            "172.16.0.0/12",
            "192.0.0.0/24",
            "192.0.2.0/24",
            "192.88.99.0/24",
            "192.168.0.0/16",
            "198.18.0.0/15",
            "198.51.100.0/24",
            "203.0.113.0/24",
            "224.0.0.0/4",
            "240.0.0.0/4");

    // IPv6 delivery is restricted to global-unicast space (2000::/3), minus
    // special, documentation, and transition ranges which may carry private
    // IPv4 destinations.
    private static final Cidr IPV6_GLOBAL_UNICAST = cidr("2000::/3");
    private static final List<Cidr> NON_PUBLIC_IPV6 = cidrs(
            "2001::/23",
            "2001:db8::/32",
            "2002::/16",
            "3fff::/20");

    private final HostAddressResolver resolver;

    public WebhookCallbackUrlPolicy() {
        this(WebhookCallbackUrlPolicy::resolveWithTimeout);
    }

    public WebhookCallbackUrlPolicy(HostAddressResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    /** Parse, normalize, resolve, and verify every address for a callback URL. */
    public ValidatedCallback validateAndResolve(String value) {
        URI uri = parseAndValidate(value);
        String host = normalizedHost(uri);
        InetAddress[] resolved;
        try {
            resolved = resolver.resolve(host);
        } catch (UnknownHostException | RuntimeException e) {
            throw new CallbackUrlRejectedException("Callback host could not be resolved");
        }
        if (resolved == null || resolved.length == 0) {
            throw new CallbackUrlRejectedException("Callback host has no addresses");
        }

        List<InetAddress> addresses = new ArrayList<>(resolved.length);
        for (InetAddress address : resolved) {
            if (address == null || !isGloballyRoutable(address)) {
                throw new CallbackUrlRejectedException("Callback host resolves to a non-public address");
            }
            addresses.add(address);
        }
        return new ValidatedCallback(uri, host, List.copyOf(addresses));
    }

    /** Validates URL syntax and policy without performing DNS resolution. */
    public URI parseAndValidate(String value) {
        if (value == null || value.isBlank() || value.length() > MAX_URL_LENGTH
                || !value.equals(value.trim()) || containsControlCharacter(value)
                || value.matches("(?is).*%(?:0[ad]|25(?:0[ad])).*")) {
            throw new CallbackUrlRejectedException("Callback URL is invalid");
        }

        final URI uri;
        try {
            uri = URI.create(value).normalize();
        } catch (IllegalArgumentException e) {
            throw new CallbackUrlRejectedException("Callback URL is invalid");
        }

        if (!uri.isAbsolute()
                || uri.isOpaque()
                || !"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null
                || uri.getRawUserInfo() != null
                || uri.getRawFragment() != null
                || (uri.getPort() != -1 && uri.getPort() != HTTPS_PORT)) {
            throw new CallbackUrlRejectedException("Callback URL must be an HTTPS URL on port 443");
        }

        String host = uri.getHost();
        if (host.endsWith(".") || host.contains("%")) {
            throw new CallbackUrlRejectedException("Callback host is invalid");
        }
        if (!host.contains(":") && !host.contains(".")) {
            throw new CallbackUrlRejectedException("Callback host must be fully qualified");
        }
        if (isNumericAddressLike(host) && !isCanonicalIpv4Literal(host)) {
            throw new CallbackUrlRejectedException("Callback IP address is invalid");
        }
        try {
            if (!host.contains(":")) {
                String asciiHost = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES);
                if (asciiHost.isBlank() || asciiHost.length() > 253) {
                    throw new CallbackUrlRejectedException("Callback host is invalid");
                }
            }
        } catch (IllegalArgumentException e) {
            throw new CallbackUrlRejectedException("Callback host is invalid");
        }

        return uri;
    }

    public static boolean isGloballyRoutable(InetAddress address) {
        byte[] bytes = address.getAddress();
        if (address instanceof Inet4Address || bytes.length == 4) {
            return isGloballyRoutableIpv4(bytes);
        }
        if (!(address instanceof Inet6Address) || bytes.length != 16
                || !IPV6_GLOBAL_UNICAST.matches(bytes)) {
            return false;
        }
        return NON_PUBLIC_IPV6.stream().noneMatch(range -> range.matches(bytes));
    }

    private static boolean isGloballyRoutableIpv4(byte[] bytes) {
        InetAddress address;
        try {
            address = InetAddress.getByAddress(bytes);
        } catch (UnknownHostException impossible) {
            return false;
        }
        if (address.isAnyLocalAddress() || address.isLoopbackAddress()
                || address.isLinkLocalAddress() || address.isSiteLocalAddress()
                || address.isMulticastAddress()) {
            return false;
        }
        return NON_PUBLIC_IPV4.stream().noneMatch(range -> range.matches(bytes));
    }

    private static String normalizedHost(URI uri) {
        String host = uri.getHost();
        if (host.startsWith("[") && host.endsWith("]")) {
            host = host.substring(1, host.length() - 1);
        }
        return host.toLowerCase(Locale.ROOT);
    }

    private static boolean containsControlCharacter(String value) {
        return value.chars().anyMatch(Character::isISOControl);
    }

    private static InetAddress[] resolveWithTimeout(String host) throws UnknownHostException {
        final Future<InetAddress[]> lookup;
        try {
            lookup = DNS_LOOKUPS.submit(() -> InetAddress.getAllByName(host));
        } catch (RuntimeException e) {
            throw new UnknownHostException("DNS lookup capacity is unavailable");
        }
        try {
            return lookup.get(DNS_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            lookup.cancel(true);
            throw new UnknownHostException("DNS lookup timed out");
        } catch (InterruptedException e) {
            lookup.cancel(true);
            Thread.currentThread().interrupt();
            throw new UnknownHostException("DNS lookup was interrupted");
        } catch (ExecutionException e) {
            UnknownHostException failure = new UnknownHostException("DNS lookup failed");
            failure.initCause(e.getCause());
            throw failure;
        }
    }

    private static ThreadFactory daemonThreadFactory() {
        return task -> {
            Thread thread = new Thread(task, "webhook-dns-lookup");
            thread.setDaemon(true);
            return thread;
        };
    }

    private static boolean isNumericAddressLike(String host) {
        return host.matches("(?i)(?:0x[0-9a-f]+|[0-9]+)(?:\\.(?:0x[0-9a-f]+|[0-9]+))*");
    }

    private static boolean isCanonicalIpv4Literal(String host) {
        String[] octets = host.split("\\.", -1);
        if (octets.length != 4) {
            return false;
        }
        for (String octet : octets) {
            if (octet.isEmpty() || (octet.length() > 1 && octet.startsWith("0"))) {
                return false;
            }
            try {
                if (Integer.parseInt(octet) > 255) {
                    return false;
                }
            } catch (NumberFormatException e) {
                return false;
            }
        }
        return true;
    }

    private static List<Cidr> cidrs(String... values) {
        return Arrays.stream(values).map(WebhookCallbackUrlPolicy::cidr).toList();
    }

    private static Cidr cidr(String value) {
        try {
            String[] parts = value.split("/", 2);
            return new Cidr(InetAddress.getByName(parts[0]).getAddress(), Integer.parseInt(parts[1]));
        } catch (UnknownHostException | NumberFormatException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @FunctionalInterface
    public interface HostAddressResolver {
        InetAddress[] resolve(String host) throws UnknownHostException;
    }

    public record ValidatedCallback(URI uri, String host, List<InetAddress> addresses) { }

    public static final class CallbackUrlRejectedException extends IllegalArgumentException {
        public CallbackUrlRejectedException(String message) {
            super(message);
        }
    }

    private record Cidr(byte[] network, int prefixLength) {
        private boolean matches(byte[] address) {
            if (address.length != network.length) {
                return false;
            }
            int fullBytes = prefixLength / 8;
            int remainingBits = prefixLength % 8;
            for (int index = 0; index < fullBytes; index++) {
                if (address[index] != network[index]) {
                    return false;
                }
            }
            if (remainingBits == 0) {
                return true;
            }
            int mask = (0xff << (8 - remainingBits)) & 0xff;
            return ((address[fullBytes] & 0xff) & mask)
                    == ((network[fullBytes] & 0xff) & mask);
        }
    }
}
