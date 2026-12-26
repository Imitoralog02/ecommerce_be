package com.neora.httpguard;

import java.nio.charset.StandardCharsets;
import java.net.URI;
import java.net.URISyntaxException;
import org.springframework.web.util.UriUtils;

final class RequestPaths {
    private RequestPaths() {}
    static String canonical(String path) {
        // Cover equivalent servlet path forms so semicolons/encoding cannot skip guards.
        String decoded = UriUtils.decode(path, StandardCharsets.UTF_8);
        String clean = decoded.replaceAll(";[^/]*", "").replaceAll("/+", "/");
        try { return new URI(null, null, clean, null).normalize().getPath().replaceAll("/+$", ""); }
        catch (URISyntaxException ex) { throw new IllegalArgumentException("Invalid request path"); }
    }
}
