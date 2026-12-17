package com.example.AviaryService.controllers;

import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ModelAttribute;

import com.example.AviaryService.entity.User;
import com.example.AviaryService.repositories.UserRepository;

// Puts isGuest on every page's model so the dashboard can show the guest
// banner (specs/001-guest-sandbox).
@ControllerAdvice(assignableTypes = UserController.class)
public class GuestModelAdvice {

    private final UserRepository userRepository;

    public GuestModelAdvice(UserRepository userRepository) {
        this.userRepository = userRepository;
    }

    @ModelAttribute
    public void addGuest(Authentication authentication, Model model) {
        boolean guest = false;
        if (authentication != null && !(authentication instanceof AnonymousAuthenticationToken)) {
            User user = userRepository.findByUsername(authentication.getName());
            guest = user != null && user.isGuest();
        }
        model.addAttribute("isGuest", guest);
    }
}
