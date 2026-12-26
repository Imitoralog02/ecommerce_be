package com.neora.httpguard;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.web.filter.OncePerRequestFilter;

public final class RequestSizeFilter extends OncePerRequestFilter {
    private final HttpGuardPolicy policy;
    public RequestSizeFilter(HttpGuardPolicy policy) { this.policy = policy; }

    @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws IOException, ServletException {
        String path;
        try { path = RequestPaths.canonical(request.getRequestURI()); }
        catch (IllegalArgumentException ex) { GuardErrors.send(response, 400, "INVALID_PATH", "Invalid request path"); return; }
        if (request.getHeader("Content-Encoding") != null && !request.getHeader("Content-Encoding").equalsIgnoreCase("identity")) {
            GuardErrors.send(response, 415, "UNSUPPORTED_ENCODING", "Compressed request bodies are not supported"); return;
        }
        int maximum = policy.bodyLimit(path);
        if (request.getContentLengthLong() > maximum) { tooLarge(response); return; }
        boolean multipart = request.getContentType() != null && request.getContentType().toLowerCase(Locale.ROOT).startsWith("multipart/");
        if (multipart && !policy.media(path)) {
            GuardErrors.send(response, 415, "UNSUPPORTED_MEDIA_TYPE", "Multipart is only accepted by media endpoints"); return;
        }
        if (multipart && !policy.gateway()) {
            // Native servlet getParts bypasses wrapped getInputStream. Its independent
            // 8MB/file,9MB/request cap also handles chunked bodies before controllers.
            chain.doFilter(request, response); return;
        }
        byte[] body = request.getInputStream().readNBytes(maximum + 1);
        if (body.length > maximum) { tooLarge(response); return; }
        chain.doFilter(new CachedRequest(request, body), response);
    }
    private static void tooLarge(HttpServletResponse response) throws IOException {
        GuardErrors.send(response, 413, "REQUEST_TOO_LARGE", "Request body exceeds the configured limit");
    }
    private static final class CachedRequest extends HttpServletRequestWrapper {
        private final byte[] body;
        CachedRequest(HttpServletRequest original, byte[] body) { super(original); this.body = body; }
        @Override public ServletInputStream getInputStream() {
            ByteArrayInputStream input = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override public int read() { return input.read(); }
                @Override public int read(byte[] bytes, int offset, int length) { return input.read(bytes, offset, length); }
                @Override public boolean isFinished() { return input.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener listener) { throw new UnsupportedOperationException("Synchronous bounded request"); }
            };
        }
        @Override public BufferedReader getReader() {
            Charset charset = getCharacterEncoding() == null ? StandardCharsets.UTF_8 : Charset.forName(getCharacterEncoding());
            return new BufferedReader(new InputStreamReader(getInputStream(), charset));
        }
    }
}
