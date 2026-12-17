package com.example.AviaryService.config;

import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.example.AviaryService.entity.User;
import com.example.AviaryService.repositories.UserRepository;
import com.example.AviaryService.services.account.SampleDataService;

// Local-only demo account with a full sample fleet. The sample data itself
// lives in SampleDataService so guest sandboxes get the same dashboard.
@Component
@Profile({"h2", "main"})
public class DemoDataSeeder implements CommandLineRunner {

    static final String USERNAME = "demo";
    static final String PASSWORD = "Demo-pass-123";

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final SampleDataService sampleData;

    public DemoDataSeeder(UserRepository userRepository, PasswordEncoder passwordEncoder,
            SampleDataService sampleData) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.sampleData = sampleData;
    }

    @Override
    public void run(String... args) {
        if (userRepository.findByUsername(USERNAME) != null) {
            return;
        }
        User demo = new User(USERNAME, passwordEncoder.encode(PASSWORD));
        userRepository.save(demo);
        sampleData.seed(demo, true);
    }
}
