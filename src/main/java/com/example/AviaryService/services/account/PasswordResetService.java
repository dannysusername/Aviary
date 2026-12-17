package com.example.AviaryService.services.account;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.AviaryService.entity.PasswordResetToken;
import com.example.AviaryService.entity.User;
import com.example.AviaryService.repositories.PasswordResetTokenRepository;
import com.example.AviaryService.repositories.UserRepository;
import com.example.AviaryService.services.messaging.EmailSender;
import com.example.AviaryService.util.SlidingWindowLimiter;

// "Forgot password?" (specs/002-forgot-password). A pilot who added a
// recovery email gets a one-time link, good for 30 minutes. Every answer
// is the same whether or not the account exists, so the page can't be used
// to find usernames. Changing the password also kills remember-me cookies,
// because their signature includes the password hash.
@Service
public class PasswordResetService {

    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    public static final Duration LINK_LIFETIME = Duration.ofMinutes(30);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final java.util.regex.Pattern EMAIL =
            java.util.regex.Pattern.compile("^[^@\\s]{1,64}@[^@\\s]+\\.[^@\\s]{2,}$");

    public enum ResetResult { OK, INVALID, USED, EXPIRED, BAD_PASSWORD }

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository tokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailSender emailSender;
    private final String baseUrl;
    private final Clock clock = Clock.systemUTC();
    private final SlidingWindowLimiter perAddress = new SlidingWindowLimiter(5, Duration.ofHours(1));
    private final SlidingWindowLimiter perAccount = new SlidingWindowLimiter(3, Duration.ofHours(1));

    public PasswordResetService(UserRepository userRepository, PasswordResetTokenRepository tokenRepository,
            PasswordEncoder passwordEncoder, EmailSender emailSender,
            @Value("${aviary.oauth.issuer}") String baseUrl) {
        this.userRepository = userRepository;
        this.tokenRepository = tokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.emailSender = emailSender;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    }

    public static boolean isValidEmail(String email) {
        return email != null && email.length() <= 254 && EMAIL.matcher(email).matches();
    }

    // Returns false only when this address asked too often; the page then says
    // to wait. Otherwise the caller shows the same "if that account exists" line.
    @Transactional
    public boolean requestLink(String usernameOrEmail, String clientAddress) {
        if (!perAddress.tryAcquire(clientAddress)) {
            return false;
        }
        String key = usernameOrEmail == null ? "" : usernameOrEmail.trim();
        if (key.isEmpty()) {
            return true;
        }
        User user = userRepository.findByUsername(key);
        if (user == null && key.contains("@")) {
            List<User> matches = userRepository.findByRecoveryEmailIgnoreCase(key);
            user = matches.size() == 1 ? matches.get(0) : null;
        }
        if (user == null || user.isGuest() || user.getRecoveryEmail() == null
                || !perAccount.tryAcquire("u" + user.getId())) {
            return true;
        }
        byte[] raw = new byte[32];
        RANDOM.nextBytes(raw);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(raw);
        tokenRepository.save(new PasswordResetToken(user, sha256(token), clock.instant().plus(LINK_LIFETIME)));
        String link = baseUrl + "/reset?token=" + token;
        if (!emailSender.isConfigured()) {
            log.warn("Password reset asked for user {} but email is not configured", user.getId());
            return true;
        }
        emailSender.send(user.getRecoveryEmail(), "Reset your Aviary password",
                "Someone asked to reset the password for the Aviary account " + user.getUsername() + ".\n\n"
                + "Open this link within 30 minutes to choose a new password:\n" + link + "\n\n"
                + "If it wasn't you, ignore this email. Your password stays the same.");
        return true;
    }

    public Optional<PasswordResetToken> find(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return tokenRepository.findByTokenHash(sha256(token));
    }

    public ResetResult check(String token) {
        Optional<PasswordResetToken> t = find(token);
        if (t.isEmpty()) return ResetResult.INVALID;
        if (t.get().getUsedAt() != null) return ResetResult.USED;
        if (clock.instant().isAfter(t.get().getExpiresAt())) return ResetResult.EXPIRED;
        return ResetResult.OK;
    }

    @Transactional
    public ResetResult reset(String token, String newPassword) {
        ResetResult state = check(token);
        if (state != ResetResult.OK) {
            return state;
        }
        if (newPassword == null || newPassword.length() < 8 || newPassword.length() > 72) {
            return ResetResult.BAD_PASSWORD;
        }
        PasswordResetToken t = find(token).orElseThrow();
        User user = t.getUser();
        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);
        t.setUsedAt(clock.instant());
        tokenRepository.save(t);
        return ResetResult.OK;
    }

    // Saves (or clears, when blank) the recovery email from the account page.
    @Transactional
    public boolean setRecoveryEmail(User user, String email) {
        String e = email == null ? "" : email.trim();
        if (e.isEmpty()) {
            user.setRecoveryEmail(null);
        } else if (isValidEmail(e)) {
            user.setRecoveryEmail(e);
        } else {
            return false;
        }
        userRepository.save(user);
        return true;
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
