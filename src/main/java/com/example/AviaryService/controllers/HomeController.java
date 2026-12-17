package com.example.AviaryService.controllers;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;

import com.example.AviaryService.services.stats.PublicStatsService;
import com.example.AviaryService.services.stats.PublicStatsSnapshot;

// The bare site address. Signed-in owners go to their dashboard. Everyone
// else sees what Aviary is, with "Try it without an account" and "Log in"
// (specs/003-public-landing), instead of a bare login form.
@Controller
public class HomeController {

    private final PublicStatsService stats;

    public HomeController(PublicStatsService stats) {
        this.stats = stats;
    }

    @GetMapping("/")
    public String home(Authentication authentication, Model model) {
        if (authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken)) {
            return "redirect:/dashboard";
        }
        try {
            PublicStatsSnapshot snap = stats.current();
            // Small numbers read as "nobody uses this"; show them once they're real.
            if (snap.aircraft() >= 10) {
                model.addAttribute("aircraftTracked", snap.aircraft());
            }
        } catch (RuntimeException e) {
            // Stats are a nice-to-have; the page never fails because of them.
        }
        return "landing";
    }
}
