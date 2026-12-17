package com.example.AviaryService.repositories;

import java.time.Instant;
import java.util.List;

import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.example.AviaryService.entity.User;

public interface UserRepository extends JpaRepository<User, Long>{
    User findByUsername(String username);

    // Forgot password (specs/002-forgot-password).
    List<User> findByRecoveryEmailIgnoreCase(String recoveryEmail);

    // Public stats (services/stats/PublicStatsService): accounts created after
    // a moment. Accounts with no createdAt (made before it was recorded) never match.
    // Guest sandboxes (specs/001-guest-sandbox) are left out of every public count.
    @Query("select count(u) from User u where u.createdAt > :since and (u.guest is null or u.guest = false)")
    long countByCreatedAtAfter(@org.springframework.data.repository.query.Param("since") Instant since);

    // Public stats: real accounts, guests left out.
    @Query("select count(u) from User u where (u.guest is null or u.guest = false)")
    long countAccounts();

    // Public stats: the newest signup times, newest first. Returns timestamps
    // only -- never User rows -- so no account details reach the stats code.
    @Query("select u.createdAt from User u where u.createdAt is not null and (u.guest is null or u.guest = false) order by u.createdAt desc")
    List<Instant> findRecentSignupTimes(Pageable page);
}
