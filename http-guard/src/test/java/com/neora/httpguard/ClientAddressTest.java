package com.neora.httpguard;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import static org.assertj.core.api.Assertions.*;

class ClientAddressTest {
    private MockHttpServletRequest request(String peer, String forwarded) {
        var request = new MockHttpServletRequest(); request.setRemoteAddr(peer);
        if (forwarded != null) request.addHeader("X-Forwarded-For", forwarded);
        return request;
    }
    @Test void ignoresSpoofedHeadersFromUntrustedSocket() {
        var resolver = new ClientAddress(List.of("10.20.0.0/24"), true);
        assertThat(resolver.resolve(request("198.51.100.1", "203.0.113.1"))).isEqualTo("198.51.100.1");
    }
    @Test void trustsOnlyNearestConfiguredProxyHops() {
        var resolver = new ClientAddress(List.of("10.20.0.0/24"), true);
        assertThat(resolver.resolve(request("10.20.0.2", "192.0.2.9, 198.51.100.1, 10.20.0.3"))).isEqualTo("198.51.100.1");
    }
    @Test void malformedOrExcessiveForwardedChainFallsBackToSocketWithoutDns() {
        var resolver = new ClientAddress(List.of("10.20.0.0/24"), true);
        for (String value : List.of("evil.example", "192.0.2.1,", "[::1]", "fe80::1%eth0", "192.0.2.1,".repeat(40))) {
            assertThat(resolver.resolve(request("10.20.0.2", value))).isEqualTo("10.20.0.2");
        }
    }
    @Test void supportsIpv6AndDoesNotTrustOtherSubnet() {
        var resolver = new ClientAddress(List.of("2001:db8:1::/48"), true);
        assertThat(resolver.resolve(request("2001:db8:1::2", "198.51.100.1"))).isEqualTo("198.51.100.1");
        assertThat(resolver.resolve(request("2001:db8:2::2", "198.51.100.1"))).contains("2001:db8:2:");
    }
    @Test void rejectsDnsAndInternetWideTrustConfiguration() {
        for (String value : List.of("0.0.0.0/0", "::/0", "proxy.example", "10.0.0.1/33", "10.0.0.1/8/1")) {
            assertThatThrownBy(() -> new ClientAddress(List.of(value), true)).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
