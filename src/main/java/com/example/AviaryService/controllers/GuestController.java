package com.example.AviaryService.controllers;

import java.time.Duration;
import java.util.List;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.PostMapping;

import com.example.AviaryService.entity.User;
import com.example.AviaryService.services.account.GuestService;
import com.example.AviaryService.util.SlidingWindowLimiter;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

// "Try Aviary without an account" (specs/001-guest-sandbox). Makes a guest
// with the sample SR22 and signs the browser in as it.
@Controller
public class GuestController {

    private final GuestService guestService;
    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();
    // Five guests an hour from one address is plenty for a person and stops
    // a script from filling the database.
    private final SlidingWindowLimiter limiter = new SlidingWindowLimiter(5, Duration.ofHours(1));

    public GuestController(GuestService guestService) {
        this.guestService = guestService;
    }

    @PostMapping("/guest/start")
    public String start(HttpServletRequest request, HttpServletResponse response, Authentication current) {
        if (current != null && current.isAuthenticated()
                && !(current instanceof org.springframework.security.authentication.AnonymousAuthenticationToken)) {
            return "redirect:/dashboard";
        }
        if (!limiter.tryAcquire(request.getRemoteAddr())) {
            return "redirect:/login?guestLimit";
        }
        User guest = guestService.createGuest();
        signIn(guest.getUsername(), request, response);
        return "redirect:/dashboard?welcome";
    }

    // Also used after a guest registers, so the new name is the one in the session.
    public void signIn(String username, HttpServletRequest request, HttpServletResponse response) {
        if (request.getSession(false) != null) {
            request.changeSessionId(); // no session fixation
        }
        Authentication auth = UsernamePasswordAuthenticationToken.authenticated(
                username, null, List.of(new SimpleGrantedAuthority("ROLE_USER")));
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
    }
}
