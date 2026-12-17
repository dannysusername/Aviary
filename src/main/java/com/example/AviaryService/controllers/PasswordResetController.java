package com.example.AviaryService.controllers;

import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import com.example.AviaryService.entity.User;
import com.example.AviaryService.repositories.UserRepository;
import com.example.AviaryService.services.account.PasswordResetService;
import com.example.AviaryService.services.account.PasswordResetService.ResetResult;

import jakarta.servlet.http.HttpServletRequest;

// /forgot, /reset and /account/recovery-email (specs/002-forgot-password).
@Controller
public class PasswordResetController {

    private final PasswordResetService resetService;
    private final UserRepository userRepository;

    public PasswordResetController(PasswordResetService resetService, UserRepository userRepository) {
        this.resetService = resetService;
        this.userRepository = userRepository;
    }

    @GetMapping("/forgot")
    public String forgot() {
        return "forgot";
    }

    @PostMapping("/forgot")
    public String sendLink(@RequestParam(defaultValue = "") String account, HttpServletRequest request, Model model) {
        boolean allowed = resetService.requestLink(account, request.getRemoteAddr());
        model.addAttribute(allowed ? "sent" : "limited", true);
        return "forgot";
    }

    @GetMapping("/reset")
    public String resetForm(@RequestParam(defaultValue = "") String token, Model model) {
        model.addAttribute("token", token);
        model.addAttribute("state", resetService.check(token).name());
        return "reset";
    }

    @PostMapping("/reset")
    public String reset(@RequestParam(defaultValue = "") String token, @RequestParam(defaultValue = "") String password,
            Model model) {
        ResetResult result = resetService.reset(token, password);
        if (result == ResetResult.OK) {
            return "redirect:/login?reset";
        }
        model.addAttribute("token", token);
        model.addAttribute("state", result.name());
        return "reset";
    }

    @GetMapping("/account/recovery-email")
    public String recoveryEmailForm(Authentication authentication, Model model) {
        User user = userRepository.findByUsername(authentication.getName());
        model.addAttribute("email", user == null ? "" : user.getRecoveryEmail());
        return "recovery-email";
    }

    @PostMapping("/account/recovery-email")
    public String saveRecoveryEmail(@RequestParam(defaultValue = "") String email, Authentication authentication,
            Model model) {
        User user = userRepository.findByUsername(authentication.getName());
        boolean ok = user != null && resetService.setRecoveryEmail(user, email);
        model.addAttribute("email", email);
        model.addAttribute(ok ? "saved" : "error", true);
        return "recovery-email";
    }
}
