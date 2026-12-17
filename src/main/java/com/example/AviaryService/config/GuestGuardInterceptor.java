package com.example.AviaryService.config;

import java.util.List;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import com.example.AviaryService.entity.User;
import com.example.AviaryService.repositories.UserRepository;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// What a guest can't do (specs/001-guest-sandbox): anything that costs
// money, sends mail or texts, links an AI assistant, or calls AeroAPI.
// Everything else in the sandbox works. A page request goes to the signup
// page with a note; a fetch from the page gets 403 with a short message the
// page shows.
@Component
public class GuestGuardInterceptor implements HandlerInterceptor {

    public static final long GUEST_CSV_MAX_BYTES = 5L * 1024 * 1024;

    private static final List<String> BLOCKED_PREFIXES = List.of(
            "/subscription", "/aeroapi", "/alerts", "/account/connections", "/account/recovery-email",
            "/oauth2/consent");
    private static final List<String> BLOCKED_EXACT = List.of("/pdf/email", "/send-now");
    // Token links clicked from an email; no session, so never a guest.
    private static final List<String> PUBLIC_ALERT_LINKS = List.of(
            "/alerts/confirm", "/alerts/decline", "/alerts/unsubscribe");

    private final UserRepository userRepository;

    public GuestGuardInterceptor(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws Exception {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        String reason = blockedReason(path, request);
        if (reason == null || !isGuest()) {
            return true;
        }
        boolean pageRequest = "GET".equals(request.getMethod())
                && String.valueOf(request.getHeader("Accept")).contains("text/html");
        if (pageRequest) {
            response.sendRedirect(request.getContextPath() + "/register?fromGuest");
        } else {
            response.setStatus(403);
            response.setContentType("application/json");
            response.getWriter().write("{\"status\":\"error\",\"error\":\"guest\",\"message\":\"" + reason + "\"}");
        }
        return false;
    }

    static String blockedReason(String path, HttpServletRequest request) {
        if (PUBLIC_ALERT_LINKS.contains(path)) {
            return null;
        }
        if (BLOCKED_EXACT.contains(path)
                || BLOCKED_PREFIXES.stream().anyMatch(p -> path.equals(p) || path.startsWith(p + "/"))) {
            return "Create a free account to use this. Your sample data comes with you.";
        }
        if ("POST".equals(request.getMethod()) && path.equals("/aircraft")) {
            return "Guests can try one aircraft. Create a free account to add more.";
        }
        if (path.equals("/logbook/upload-csv") && request.getContentLengthLong() > GUEST_CSV_MAX_BYTES) {
            return "Guests can upload logbooks up to 5 MB. Create a free account for bigger files.";
        }
        return null;
    }

    private boolean isGuest() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || auth instanceof AnonymousAuthenticationToken || !auth.isAuthenticated()) {
            return false;
        }
        User user = userRepository.findByUsername(auth.getName());
        return user != null && user.isGuest();
    }
}
