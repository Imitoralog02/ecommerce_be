package com.neora.httpguard;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;

/** Walk XFF from the socket peer towards the client, trusting only configured hops. */
public final class ClientAddress {
    public static final String ATTRIBUTE = ClientAddress.class.getName() + ".verified";
    private final List<Network> proxies;

    public ClientAddress(List<String> ranges, boolean strict) {
        proxies = ranges.stream().map(Network::parse).toList();
        if (strict && proxies.stream().anyMatch(network -> network.prefix == 0)) {
            throw new IllegalArgumentException("HTTP_TRUSTED_PROXIES cannot trust the entire internet");
        }
    }

    public String resolve(HttpServletRequest request) {
        String peer = numeric(request.getRemoteAddr()).getHostAddress();
        if (!trusted(peer)) return peer;
        List<String> hops = new ArrayList<>();
        var headers = request.getHeaders("X-Forwarded-For");
        while (headers.hasMoreElements()) {
            String header = headers.nextElement();
            if (header.length() > 2048) return peer;
            for (String item : header.split(",", -1)) {
                if (hops.size() >= 32) return peer;
                try { hops.add(numeric(item.strip()).getHostAddress()); }
                catch (IllegalArgumentException ex) { return peer; }
            }
        }
        for (int index = hops.size() - 1; index >= 0 && trusted(peer); index--) peer = hops.get(index);
        return peer;
    }

    private boolean trusted(String ip) { return proxies.stream().anyMatch(network -> network.contains(ip)); }
    private static InetAddress numeric(String value) {
        // Never allow user-supplied DNS names or IPv6 zone identifiers to trigger resolution.
        if (value == null || !value.matches("[0-9a-fA-F:.]+") || (!value.contains(":") && !value.matches("[0-9]+\\.[0-9]+\\.[0-9]+\\.[0-9]+"))) {
            throw new IllegalArgumentException("Expected numeric IP address");
        }
        try { return InetAddress.getByName(value); }
        catch (UnknownHostException ex) { throw new IllegalArgumentException("Invalid IP address"); }
    }

    private record Network(byte[] address, int prefix) {
        static Network parse(String value) {
            try {
                String[] parts = value.split("/", -1);
                if (parts.length > 2) throw new IllegalArgumentException();
                byte[] ip = numeric(parts[0]).getAddress();
                int prefix = parts.length == 1 ? ip.length * 8 : Integer.parseInt(parts[1]);
                if (prefix < 0 || prefix > ip.length * 8) throw new IllegalArgumentException();
                return new Network(ip, prefix);
            } catch (IllegalArgumentException ex) { throw new IllegalArgumentException("Invalid HTTP_TRUSTED_PROXIES IP/CIDR"); }
        }
        boolean contains(String value) {
            byte[] ip = numeric(value).getAddress();
            if (ip.length != address.length) return false;
            for (int bit = 0; bit < prefix; bit++) {
                int mask = 1 << (7 - bit % 8);
                if ((ip[bit / 8] & mask) != (address[bit / 8] & mask)) return false;
            }
            return true;
        }
    }
}
