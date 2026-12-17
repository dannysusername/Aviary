package com.example.AviaryService.services.account;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.AviaryService.entity.Aircraft;
import com.example.AviaryService.entity.User;
import com.example.AviaryService.repositories.UserRepository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

// Guest sandbox (specs/001-guest-sandbox). A visitor presses "Try Aviary
// without an account" and gets a real, throwaway account filled with the
// sample SR22, so every page works with no setup. Guests:
//   - live 7 days (guestExpiresAt), then purgeExpired() removes them;
//   - can't spend money or reach the outside world (GuestGuardInterceptor);
//   - become a normal account in place when they register (convert()).
// No timer is added: the purge runs lazily, at most once an hour, when the
// next guest starts. That keeps the Neon free plan able to scale to zero.
@Service
public class GuestService {

    private static final Logger log = LoggerFactory.getLogger(GuestService.class);
    public static final Duration GUEST_LIFETIME = Duration.ofDays(7);
    private static final Duration PURGE_EVERY = Duration.ofHours(1);
    private static final SecureRandom RANDOM = new SecureRandom();

    // Child tables first, so no foreign key is left pointing at a deleted row.
    private static final List<String> CHILD_ENTITIES = List.of(
            "PasswordResetToken", "FlightSuggestion", "ImportProposal", "StatusSheetImportRecord", "StatusSheetItem",
            "FlightLog", "Subscription", "AlertRecipient", "AlertPreference", "DescriptionOption");

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final SampleDataService sampleData;
    private final Clock clock;
    private final AtomicReference<Instant> lastPurge = new AtomicReference<>(Instant.EPOCH);

    @PersistenceContext
    private EntityManager em;

    @org.springframework.beans.factory.annotation.Autowired
    public GuestService(UserRepository userRepository, PasswordEncoder passwordEncoder,
            SampleDataService sampleData) {
        this(userRepository, passwordEncoder, sampleData, Clock.systemUTC());
    }

    GuestService(UserRepository userRepository, PasswordEncoder passwordEncoder,
            SampleDataService sampleData, Clock clock) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.sampleData = sampleData;
        this.clock = clock;
    }

    // Makes a guest with the sample aircraft and returns it. The caller signs
    // it in. The password is random and never shown: a guest can only come
    // back through the same browser session (or remember-me is skipped).
    @Transactional
    public User createGuest() {
        maybePurge();
        String name;
        do {
            name = "guest-" + randomHex(5);
        } while (userRepository.findByUsername(name) != null);
        User guest = new User(name, passwordEncoder.encode(randomHex(24)));
        guest.setGuest(true);
        guest.setGuestExpiresAt(clock.instant().plus(GUEST_LIFETIME));
        userRepository.save(guest);
        Aircraft sr22 = sampleData.seed(guest, false);
        guest.setLastViewedAircraft(sr22);
        userRepository.save(guest);
        return guest;
    }

    // Turns a guest into a normal account, keeping everything they did.
    @Transactional
    public void convert(User guest, String username, String rawPassword) {
        guest.setUsername(username);
        guest.setPassword(passwordEncoder.encode(rawPassword));
        guest.setGuest(false);
        guest.setGuestExpiresAt(null);
        userRepository.save(guest);
    }

    // At most once an hour, and only when a guest starts.
    void maybePurge() {
        Instant now = clock.instant();
        Instant last = lastPurge.get();
        if (now.isBefore(last.plus(PURGE_EVERY)) || !lastPurge.compareAndSet(last, now)) {
            return;
        }
        int removed = purgeExpired();
        if (removed > 0) {
            log.info("Removed {} expired guest account(s)", removed);
        }
    }

    // Deletes every guest whose 7 days are up, with all their rows.
    @Transactional
    public int purgeExpired() {
        List<Long> ids = em.createQuery(
                "select u.id from User u where u.guest = true and u.guestExpiresAt < :now", Long.class)
                .setParameter("now", clock.instant())
                .getResultList();
        if (ids.isEmpty()) {
            return 0;
        }
        for (String entity : CHILD_ENTITIES) {
            em.createQuery("delete from " + entity + " e where e.user.id in :ids")
                    .setParameter("ids", ids).executeUpdate();
        }
        em.createQuery("update User u set u.lastViewedAircraft = null where u.id in :ids")
                .setParameter("ids", ids).executeUpdate();
        em.createQuery("delete from Aircraft a where a.user.id in :ids")
                .setParameter("ids", ids).executeUpdate();
        em.createQuery("delete from User u where u.id in :ids")
                .setParameter("ids", ids).executeUpdate();
        em.clear();
        return ids.size();
    }

    private static String randomHex(int bytes) {
        byte[] b = new byte[bytes];
        RANDOM.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }
}
