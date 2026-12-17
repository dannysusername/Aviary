package com.example.AviaryService.entity;

import jakarta.persistence.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import com.example.AviaryService.config.AeroApiKeyConverter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonManagedReference;

@Entity
@Table(name = "users")
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private long Id;

    @Column(unique = true, nullable = false)
    private String username;

    @Column(nullable = false)
    private String password;

    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL)
    @JsonManagedReference
    private List<StatusSheetItem> statusSheet;

    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL)
    @JsonManagedReference
    private List<FlightLog> flightLogs;

    // The owner's fleet. Every account has at least one; the per-plane info
    // card, hours and baselines that used to be columns here now live on
    // Aircraft. The old users columns stay in the table, unmapped, for one
    // release so a code rollback still finds them (AircraftBackfill reads
    // them once). See specs/003-multi-aircraft-fleet/research.md R1, R3.
    @OneToMany(mappedBy = "user", cascade = CascadeType.ALL)
    @OrderBy("id ASC")
    @JsonIgnore
    private List<Aircraft> aircraft = new ArrayList<>();

    // The aircraft the dashboard opens on. Null or dangling -> first aircraft.
    @ManyToOne
    @JoinColumn(name = "last_viewed_aircraft_id")
    @JsonIgnore
    private Aircraft lastViewedAircraft;

    @Convert(converter = AeroApiKeyConverter.class)
    @Column
    private String aeroApiKey;

    // Guest sandbox: a real but anonymous account made by "Try Aviary without
    // an account". Registering converts it in place, so nothing the guest did
    // is lost. Boxed with a column default so ddl-auto=update can add the
    // column to an existing users table.
    @Column(columnDefinition = "boolean default false")
    @JsonIgnore
    private Boolean guest = false;

    @Column(name = "guest_expires_at")
    @JsonIgnore
    private Instant guestExpiresAt;

    // Optional address for "Forgot password?" (specs/002-forgot-password).
    // Accounts made before this have none; they can add one any time.
    @Column(name = "recovery_email", length = 254)
    @JsonIgnore
    private String recoveryEmail;

    // When the account was created. Set once on first save, never changed.
    // Null for accounts made before this was recorded (2026-11): those aren't
    // given guessed dates. Feeds the public signup feed (specs/004-public-aviary-stats).
    @Column(name = "created_at", updatable = false)
    @JsonIgnore
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            // Microseconds: what the database keeps. Linux clocks give
            // nanoseconds, so without this the saved value reads back different.
            createdAt = Instant.now().truncatedTo(ChronoUnit.MICROS);
        }
    }

    public User(){

    }

    public User(String username, String password){
        this.username = username;
        this.password = password;
        this.aeroApiKey = "";
    }

    public long getId() {
        return Id;
    }

    public String getUsername() {
        return username;
    }

    public String getPassword() {
        return password;
    }

    public List<StatusSheetItem> getStatusSheetItem() {
        return statusSheet;
    }

    public void setId(long id) {
        Id = id;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public void setStatusSheetItem(List<StatusSheetItem> statusSheet) {
        this.statusSheet = statusSheet;
    }

    public List<FlightLog> getFlightLogs() {
        return flightLogs;
    }

    public void setFlightLogs(List<FlightLog> flightLogs) {
        this.flightLogs = flightLogs;
    }

    public List<Aircraft> getAircraft() { return aircraft; }
    public void setAircraft(List<Aircraft> aircraft) { this.aircraft = aircraft; }

    public Aircraft getLastViewedAircraft() { return lastViewedAircraft; }
    public void setLastViewedAircraft(Aircraft lastViewedAircraft) { this.lastViewedAircraft = lastViewedAircraft; }

    public Instant getCreatedAt() { return createdAt; }
    // Tests only: lets a test place a signup at a known moment.
    public void setCreatedAt(Instant createdAt) { this.createdAt = createdAt; }

    public String getAeroApiKey() {
        return aeroApiKey;
    }

    public void setAeroApiKey(String aeroApiKey) {
        this.aeroApiKey = aeroApiKey;
    }

    public boolean isGuest() { return Boolean.TRUE.equals(guest); }
    public void setGuest(boolean guest) { this.guest = guest; }
    public String getRecoveryEmail() { return recoveryEmail; }
    public void setRecoveryEmail(String recoveryEmail) { this.recoveryEmail = recoveryEmail; }
    public Instant getGuestExpiresAt() { return guestExpiresAt; }
    public void setGuestExpiresAt(Instant guestExpiresAt) { this.guestExpiresAt = guestExpiresAt; }
}
