package com.example.AviaryService.services.account;

import java.util.HashMap;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;

import com.example.AviaryService.entity.Aircraft;
import com.example.AviaryService.entity.User;
import com.example.AviaryService.repositories.AircraftRepository;
import com.example.AviaryService.repositories.UserRepository;
import com.example.AviaryService.services.aircraft.AircraftValidationException;
import com.example.AviaryService.util.Validation;

// User accounts. Registers new users (checking the username and password
// rules) and saves the info card (on one aircraft) and the account-wide
// AeroAPI key.
@Service
public class UserService {
    
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final AircraftRepository aircraftRepository;
    private final GuestService guestService;

    public UserService(UserRepository userRepository, PasswordEncoder passwordEncoder,
            AircraftRepository aircraftRepository, GuestService guestService) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.aircraftRepository = aircraftRepository;
        this.guestService = guestService;
    }

    @Transactional
    public String registerUser(String username, String password, Model model) {
        return registerUser(username, password, null, model, null);
    }

    // With a signed-in guest, the guest account itself becomes the new
    // account (name and password changed, guest flag cleared), so the
    // aircraft and logs they made stay. specs/001-guest-sandbox.
    @Transactional
    public String registerUser(String username, String password, String recoveryEmail, Model model, User guest) {
        username = username == null ? "" : username.trim();
        String email = recoveryEmail == null ? "" : recoveryEmail.trim();
        String error = checkNewAccount(username, password);
        if (error == null && !email.isEmpty() && !PasswordResetService.isValidEmail(email)) {
            error = "That recovery email doesn't look right. Leave it empty to skip it.";
        }
        if (error != null) {
            model.addAttribute("error", error);
            model.addAttribute("guestSignup", guest != null);
            return "register";
        }
        if (guest != null && guest.isGuest()) {
            guest.setRecoveryEmail(email.isEmpty() ? null : email);
            guestService.convert(guest, username, password);
            return "converted";
        }
        User user = new User(username, passwordEncoder.encode(password));
        user.setRecoveryEmail(email.isEmpty() ? null : email);
        userRepository.save(user);
        // Every account starts with one empty aircraft, so the first-run
        // dashboard looks the same as before fleets existed.
        Aircraft first = aircraftRepository.save(new Aircraft(user));
        user.setLastViewedAircraft(first);
        userRepository.save(user);
        return "redirect:/login";
    }

    // Same rules as the register.html inputs; checked here too because the
    // form can be bypassed. BCrypt ignores anything past 72 bytes.
    private String checkNewAccount(String username, String password) {
        if (!username.matches("[A-Za-z0-9._-]{3,50}")) {
            return "Username must be 3-50 characters: letters, numbers, dot, underscore or dash.";
        }
        if (username.toLowerCase().startsWith("guest-")) {
            return "Usernames starting with guest- are kept for guests. Please pick another.";
        }
        if (password == null || password.length() < 8 || password.length() > 72) {
            return "Password must be 8-72 characters.";
        }
        if (userRepository.findByUsername(username) != null) {
            return "Username already exists";
        }
        return null;
    }

    // Info card fields go on the aircraft the dashboard is showing; the
    // AeroAPI key is account-wide. Throws IllegalArgumentException (or its
    // AircraftValidationException subclass) for bad input.
    @Transactional
    public void updateUserInfo(Map<String, String> data, User user, Aircraft aircraft) {
        if (user == null) {
            throw new IllegalArgumentException("User not found");
        }
        // Pre-rename key ("ownerName") from a tab still running the old page.
        // The new key wins. Remove after 2026-12-31 (spec 009).
        if (!data.containsKey("operatorName") && data.containsKey("ownerName")) {
            data = new java.util.HashMap<>(data);
            data.put("operatorName", data.get("ownerName"));
        }

        Validation.maxLength("Make/model", data.get("makeModel"));
        Validation.maxLength("Operator name", data.get("operatorName"));
        Validation.maxLength("Serial number", data.get("makeModelSN"));
        // Stored encrypted (AeroApiKeyConverter), which roughly doubles the
        // length, so the plain key has a tighter limit than the column.
        Validation.maxLength("AeroAPI key", data.get("aeroApiKey"), 100);
        // A guest account is thrown away after 7 days, so it never holds a
        // paid key (specs/001-guest-sandbox).
        String newApiKey = data.get("aeroApiKey");
        if (user.isGuest() && newApiKey != null && !newApiKey.isBlank()) {
            throw new IllegalArgumentException("Create a free account to add an AeroAPI key.");
        }

        if (data.containsKey("tailNumber")) {
            String tailNumber = data.get("tailNumber");
            try {
                Validation.requireValidTailNumber(tailNumber, false);
            } catch (IllegalArgumentException e) {
                throw new AircraftValidationException("tailNumber", e.getMessage());
            }
            String key = Validation.tailNumberKey(tailNumber);
            if (key != null && aircraftRepository.existsByUserAndTailNumberKeyAndIdNot(user, key, aircraft.getId())) {
                throw new AircraftValidationException("tailNumber", "You already have an aircraft with this tail number.");
            }
            // Upper-cased (Aircraft.setTailNumber), matching how
            // SubscriptionService stores the subscribed registration, so the
            // dashboard-vs-subscription mismatch check compares like for like.
            aircraft.setTailNumber(tailNumber);
        }
        if (data.containsKey("makeModel")) aircraft.setMakeModel(data.get("makeModel"));
        if (data.containsKey("operatorName")) aircraft.setOperatorName(data.get("operatorName"));
        if (data.containsKey("makeModelSN")) aircraft.setMakeModelSN(data.get("makeModelSN"));
        if (data.containsKey("aeroApiKey")) user.setAeroApiKey(data.get("aeroApiKey"));

        aircraftRepository.save(aircraft);
        userRepository.save(user);
    }

}
