package com.neora.httpguard;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;

final class GuardErrors {
    private GuardErrors() {}
    static void send(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.setHeader("Cache-Control", "no-store");
        // Only fixed internal messages/codes are passed here, never request data or secrets.
        response.getWriter().write("{\"code\":\"" + code + "\",\"message\":\"" + message + "\"}");
    }
}
