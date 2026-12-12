package com.vsnt.user.security;

import com.vsnt.common_lib.security.WebhookCallbackUrlPolicy;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.UnknownHostException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WebhookCallbackUrlPolicyTest {
    private static final InetAddress PUBLIC_V4 = address("93.184.216.34");
    private static final InetAddress PUBLIC_V6 = address("2001:4860:4860::8888");

    @Test
    void acceptsHttpsCallbackWhenEveryDnsAnswerIsPublic() {
        WebhookCallbackUrlPolicy policy = new WebhookCallbackUrlPolicy(
                host -> new InetAddress[] {PUBLIC_V4, PUBLIC_V6});

        var callback = policy.validateAndResolve("https://hooks.example.test/assets?tenant=acme");

        assertEquals("hooks.example.test", callback.host());
        assertEquals(2, callback.addresses().size());
        assertEquals("https://hooks.example.test/assets?tenant=acme", callback.uri().toASCIIString());
    }

    @Test
    void rejectsUnsupportedSchemesPortsCredentialsFragmentsAndControlCharacters() {
        WebhookCallbackUrlPolicy policy = policyFor(PUBLIC_V4);

        for (String url : new String[] {
                "http://hooks.example.test/callback",
                "https://hooks.example.test:8443/callback",
                "https://user:pass@hooks.example.test/callback",
                "https://hooks.example.test/callback#fragment",
                "https://internal-only/callback",
                " https://hooks.example.test/callback",
                "https://hooks.example.test/%0dheader",
                "https://2130706433/callback",
                "https://0177.0.0.1/callback",
                "https://0x7f000001/callback",
                "https://127.1/callback"
        }) {
            assertThrows(WebhookCallbackUrlPolicy.CallbackUrlRejectedException.class,
                    () -> policy.validateAndResolve(url), url);
        }
    }

    @Test
    void rejectsNonPublicAndMixedDnsAnswers() {
        for (String address : new String[] {
                "127.0.0.1",
                "10.10.0.1",
                "100.64.0.1",
                "100.127.1.1",
                "172.31.255.1",
                "169.254.169.254",
                "192.0.2.1",
                "198.18.0.1",
                "198.19.255.1",
                "224.0.0.1",
                "::1",
                "fc00::1",
                "fe80::1",
                "2001:1ff::1",
                "2001:db8::1",
                "2002::1",
                "3fff:fff::1"
        }) {
            assertTrue(!WebhookCallbackUrlPolicy.isGloballyRoutable(address(address)), address);
        }

        WebhookCallbackUrlPolicy mixedAnswerPolicy = new WebhookCallbackUrlPolicy(
                host -> new InetAddress[] {PUBLIC_V4, address("127.0.0.1")});
        assertThrows(WebhookCallbackUrlPolicy.CallbackUrlRejectedException.class,
                () -> mixedAnswerPolicy.validateAndResolve("https://hooks.example.test/callback"));
    }

    @Test
    void reportsDnsFailureAsRejectedCallback() {
        WebhookCallbackUrlPolicy policy = new WebhookCallbackUrlPolicy(host -> {
            throw new UnknownHostException("private diagnostic should not escape");
        });

        var error = assertThrows(WebhookCallbackUrlPolicy.CallbackUrlRejectedException.class,
                () -> policy.validateAndResolve("https://hooks.example.test/callback"));

        assertEquals("Callback host could not be resolved", error.getMessage());
    }

    private static WebhookCallbackUrlPolicy policyFor(InetAddress answer) {
        return new WebhookCallbackUrlPolicy(host -> new InetAddress[] {answer});
    }

    private static InetAddress address(String value) {
        try {
            return InetAddress.getByName(value);
        } catch (UnknownHostException e) {
            throw new AssertionError(e);
        }
    }
}
