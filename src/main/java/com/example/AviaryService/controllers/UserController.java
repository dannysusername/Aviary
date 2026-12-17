package com.example.AviaryService.controllers;

import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import com.example.AviaryService.config.CurrentAircraft;
import com.example.AviaryService.entity.Aircraft;
import com.example.AviaryService.entity.DescriptionOption;
import com.example.AviaryService.entity.FlightLog;
import com.example.AviaryService.entity.StatusSheetItem;
import com.example.AviaryService.entity.User;
import com.example.AviaryService.entity.DTO.StatusSheetItemUpdateDTO;
import com.example.AviaryService.repositories.DescriptionOptionRepository;
import com.example.AviaryService.repositories.StatusSheetItemRepository;
import com.example.AviaryService.repositories.UserRepository;
import com.example.AviaryService.services.flights.AeroApiClient;
import com.example.AviaryService.services.dashboard.DescriptionOptionService;
import com.example.AviaryService.services.flights.FlightLogService;
import com.example.AviaryService.services.flights.FlightSuggestionService;
import com.example.AviaryService.services.flights.FlightSyncService;
import com.example.AviaryService.services.flights.GarminCsvService;
import com.example.AviaryService.services.dashboard.HoursService;
import com.example.AviaryService.services.messaging.OutboundEmailLimiter;
import com.example.AviaryService.services.dashboard.PdfExportService;
import com.example.AviaryService.services.messaging.EmailSender;
import com.example.AviaryService.services.flights.SubscriptionService;
import com.example.AviaryService.services.dashboard.StatusSheetService;
import com.example.AviaryService.services.account.UserService;
import com.example.AviaryService.services.aircraft.AircraftService;
import com.example.AviaryService.services.aircraft.AircraftValidationException;
import com.example.AviaryService.services.aircraft.FleetSummaryService;
import com.example.AviaryService.util.DueDateAutoFill;
import com.example.AviaryService.util.Validation;

import org.apache.catalina.connector.Response;
//import org.checkerframework.checker.units.qual.Speed;
import org.slf4j.Logger;
//import org.slf4j.LoggerFactory;

//import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

// The main app. Handles almost everything a logged-in owner does:
// register and login pages, the dashboard, aircraft hours, the maintenance
// Status Sheet item, flight logs (including Garmin CSV upload), suggested flights,
// flight-tracking subscriptions, and the PDF report.
//
// Uses @Controller (not @RestController) so it can return HTML pages like
// /login and /dashboard. Methods marked @ResponseBody send back JSON instead.
@Controller
public class UserController {
    private final UserRepository userRepository;
    private final StatusSheetItemRepository statusSheetItemRepository;
    private final PasswordEncoder passwordEncoder;
    private static final Logger log = LoggerFactory.getLogger(UserController.class);

    private final SubscriptionService subscriptionService;
    private final UserService userService;
    private final StatusSheetService statusSheetService;
    private final DescriptionOptionService descriptionOptionService;
    private final HoursService hoursService;
    private final FlightSuggestionService flightSuggestionService;
    private final com.example.AviaryService.repositories.FlightSuggestionRepository flightSuggestionRepository;
    private final com.example.AviaryService.repositories.SubscriptionRepository subscriptionRepository;
    private final AeroApiClient aeroApiClient;
    private final FlightSyncService flightSyncService;
    private final PdfExportService pdfExportService;
    private final EmailSender emailSender;
    private final OutboundEmailLimiter emailLimiter;
    private final FlightLogService flightLogService;
    private final GarminCsvService garminCsvService;
    private final AircraftService aircraftService;
    private final FleetSummaryService fleetSummaryService;
    // Spec 011: Time Left pills use the same "due soon" window as alert emails.
    @org.springframework.beans.factory.annotation.Autowired
    private com.example.AviaryService.repositories.AlertPreferenceRepository alertPreferenceRepository;
    @org.springframework.beans.factory.annotation.Autowired
    private GuestController guestController;

    public UserController(UserRepository userRepository, StatusSheetItemRepository statusSheetItemRepository,
            PasswordEncoder passwordEncoder, DescriptionOptionRepository descriptionOptionRepository,
            SubscriptionService subscriptionService, UserService userService,
            StatusSheetService statusSheetService, DescriptionOptionService descriptionOptionService, HoursService hoursService,
            FlightSuggestionService flightSuggestionService,
            com.example.AviaryService.repositories.FlightSuggestionRepository flightSuggestionRepository,
            com.example.AviaryService.repositories.SubscriptionRepository subscriptionRepository,
            AeroApiClient aeroApiClient, FlightSyncService flightSyncService, PdfExportService pdfExportService,
            EmailSender emailSender, OutboundEmailLimiter emailLimiter,
            FlightLogService flightLogService, GarminCsvService garminCsvService,
            AircraftService aircraftService, FleetSummaryService fleetSummaryService) {

        this.userRepository = userRepository;
        this.statusSheetItemRepository = statusSheetItemRepository;
        this.passwordEncoder = passwordEncoder;

        this.subscriptionService = subscriptionService;
        this.userService = userService;
        this.statusSheetService = statusSheetService;
        this.descriptionOptionService = descriptionOptionService;
        this.hoursService = hoursService;
        this.flightSuggestionService = flightSuggestionService;
        this.flightSuggestionRepository = flightSuggestionRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.aeroApiClient = aeroApiClient;
        this.flightSyncService = flightSyncService;
        this.pdfExportService = pdfExportService;
        this.emailSender = emailSender;
        this.emailLimiter = emailLimiter;
        this.flightLogService = flightLogService;
        this.garminCsvService = garminCsvService;
        this.aircraftService = aircraftService;
        this.fleetSummaryService = fleetSummaryService;
    }

    @GetMapping("/register")
    public String showRegisterForm(Authentication authentication, Model model) {
        User guest = currentGuest(authentication);
        model.addAttribute("guestSignup", guest != null);
        return "register";
    }

    // A signed-in guest keeps everything: their account is renamed in place
    // and the session moves to the new name (specs/001-guest-sandbox).
    @PostMapping("/register")
    public String registerUser(@RequestParam String username, @RequestParam String password,
            @RequestParam(required = false) String recoveryEmail, Model model,
            Authentication authentication, jakarta.servlet.http.HttpServletRequest request,
            jakarta.servlet.http.HttpServletResponse response) {
        User guest = currentGuest(authentication);
        String view = userService.registerUser(username, password, recoveryEmail, model, guest);
        if ("converted".equals(view)) {
            guestController.signIn(username.trim(), request, response);
            return "redirect:/dashboard?accountCreated";
        }
        return view;
    }

    private User currentGuest(Authentication authentication) {
        if (authentication == null || authentication instanceof org.springframework.security.authentication.AnonymousAuthenticationToken) {
            return null;
        }
        User user = userRepository.findByUsername(authentication.getName());
        return user != null && user.isGuest() ? user : null;
    }

    @GetMapping("/login")
    public String showLoginForm() {
        return "login";
    }

    @PostMapping("/updateUserInfo")
    @ResponseBody
    public ResponseEntity<Map<String, String>> updateUserInfo(
        @RequestBody Map<String, String> data,
        @CurrentAircraft Aircraft aircraft,
        Authentication authentication) {
            try {
                User user = userRepository.findByUsername(authentication.getName());
                userService.updateUserInfo(data, user, aircraft);
                return ResponseEntity.ok(Map.of("status", "success"));
            } catch (AircraftValidationException e) {
                return ResponseEntity.badRequest().body(Map.of("status", "error", "field", e.getField(), "message", e.getMessage()));
            } catch (IllegalArgumentException e) {
                return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
            }
    }

    @GetMapping("/dashboard")
    public String showDashboard(@RequestParam(name = "aircraft", required = false) Long aircraftParam,
            Model model, Authentication authentication) {
        String username = authentication.getName();
        User user = userRepository.findByUsername(username);
        // ?aircraft= picks the plane (404 if it isn't this account's);
        // otherwise the last one viewed, else the first. See research.md R4.
        Aircraft aircraft;
        try {
            aircraft = aircraftService.resolveForDashboard(user, aircraftParam);
        } catch (com.example.AviaryService.services.aircraft.AircraftNotFoundException e) {
            throw new org.springframework.web.server.ResponseStatusException(HttpStatus.NOT_FOUND, "Aircraft not found");
        }
        List<Aircraft> fleet = aircraftService.listFor(user);
        Map<Long, FleetSummaryService.Counts> counts = fleetSummaryService.summarize(user, java.time.LocalDate.now());
        final Long currentId = aircraft.getId();
        model.addAttribute("username", username);
        model.addAttribute("aircraft", aircraft);
        model.addAttribute("aircraftId", currentId);
        model.addAttribute("fleet", AircraftController.fleetView(fleet, counts, currentId));
        model.addAttribute("fleetSize", fleet.size());
        model.addAttribute("maxAircraft", Aircraft.MAX_PER_USER);
        // Dot on the picker button: another plane needs attention.
        model.addAttribute("otherAircraftOverdue", counts.entrySet().stream()
            .anyMatch(e -> !e.getKey().equals(currentId) && e.getValue().overdue() > 0));
        model.addAttribute("aircraftRowCount", aircraftService.rowCount(aircraft));
        model.addAttribute("aircraftFlightCount", aircraftService.flightCount(aircraft));
        model.addAttribute("statusSheetItems", statusSheetItemRepository.findByAircraftOrderByStatusSheetOrderAsc(aircraft));
        model.addAttribute("descriptionOptions", descriptionOptionService.cleanupAndLoadDescriptionOptions(user));
        com.example.AviaryService.entity.AlertPreference pref = alertPreferenceRepository.findByUser(user)
            .orElseGet(com.example.AviaryService.entity.AlertPreference::new);
        model.addAttribute("leadTimeDays", pref.getLeadTimeDays());
        model.addAttribute("leadTimeHours", pref.getLeadTimeHours());
        model.addAttribute("hobbsTimeHours", aircraft.getHobbsTimeHours());
        model.addAttribute("timeInServiceHours", aircraft.getTimeInServiceHours());

        model.addAttribute("makeModel", aircraft.getMakeModel());
        model.addAttribute("tailNumber", aircraft.getTailNumber());
        model.addAttribute("operatorName", aircraft.getOperatorName());
        model.addAttribute("makeModelSN", aircraft.getMakeModelSN());
        model.addAttribute("flightlogs", flightLogService.listFor(aircraft));
        model.addAttribute("hobbsTimeUpdatedAt", aircraft.getHobbsTimeUpdatedAt() != null ? aircraft.getHobbsTimeUpdatedAt().toString() : null);
        model.addAttribute("timeInServiceUpdatedAt", aircraft.getTimeInServiceUpdatedAt() != null ? aircraft.getTimeInServiceUpdatedAt().toString() : null);
        model.addAttribute("hobbsTimeUpdatedSource", aircraft.getHobbsTimeUpdatedSource());
        model.addAttribute("timeInServiceUpdatedSource", aircraft.getTimeInServiceUpdatedSource());
        String aeroApiKey = user.getAeroApiKey();
        boolean hasAeroApiKey = aeroApiKey != null && !aeroApiKey.isEmpty();
        model.addAttribute("aeroApiKey", hasAeroApiKey
            ? "••••" + aeroApiKey.substring(Math.max(0, aeroApiKey.length() - 4))
            : "");
        model.addAttribute("hasAeroApiKey", hasAeroApiKey);
        model.addAttribute("flightSuggestions", flightSuggestionRepository.findByAircraftAndStatus(aircraft, "pending"));

        com.example.AviaryService.entity.Subscription subscription =
            subscriptionRepository.findByAircraft(aircraft).orElse(null);
        model.addAttribute("subscriptionActive", subscription != null && subscription.isActive());
        model.addAttribute("subscriptionExists", subscription != null);
        model.addAttribute("subscribedRegistration", subscription != null ? subscription.getTailNumber() : "");
        model.addAttribute("pollIntervalDays", subscription != null ? subscription.getPollIntervalDays() : 1);
        model.addAttribute("preferredCheckHour", subscription != null ? subscription.getPreferredCheckHour() : 3);
        model.addAttribute("aeroDefaultLookbackDays", AeroApiClient.DEFAULT_LOOKBACK_DAYS);
        model.addAttribute("aeroMaxStartDaysBack", AeroApiClient.MAX_START_DAYS_BACK);
        model.addAttribute("aeroMaxEndDaysAhead", AeroApiClient.MAX_END_DAYS_AHEAD);

        return "dashboard";
    }

    // Share menu's Download PDF. Server-side rendering (openhtmltopdf) --
    // see docs/specs/SHARE_EXPORT_SPEC.md and PdfExportService. Real vector
    // text/tables, not the earlier client-side screenshot approach.
    // `today` is the browser's local date, so Time Left in the PDF matches the
    // dashboard even when the server's UTC date differs. Only trusted within a
    // day of the server's date; anything else falls back to the server's.
    @GetMapping("/pdf")
    public ResponseEntity<byte[]> downloadPdf(@RequestParam(required = false) String today,
            @CurrentAircraft Aircraft aircraft, Authentication authentication) {
        User user = userRepository.findByUsername(authentication.getName());
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        java.time.LocalDate serverToday = java.time.LocalDate.now();
        java.time.LocalDate asOf = serverToday;
        try {
            java.time.LocalDate clientToday = today == null ? null : java.time.LocalDate.parse(today);
            if (clientToday != null && Math.abs(java.time.temporal.ChronoUnit.DAYS.between(serverToday, clientToday)) <= 1) {
                asOf = clientToday;
            }
        } catch (java.time.format.DateTimeParseException ignored) {
            // bad value -> server date
        }
        byte[] pdf = pdfExportService.generateDashboardPdf(aircraft, asOf, leadTimesFor(user));

        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_PDF);
        headers.setContentDisposition(org.springframework.http.ContentDisposition.attachment()
            .filename("Aviary_Dashboard_" + asOf + ".pdf")
            .build());
        return new ResponseEntity<>(pdf, headers, HttpStatus.OK);
    }

    // Share menu's "Email PDF" -- generates the same dashboard PDF as GET /pdf
    // and sends it to an arbitrary recipient by email. See
    // docs/specs/SHARE_EXPORT_SPEC.md ("Channels -> Email"). Note the spec's
    // cross-cutting concerns: recipient validation plus the shared per-user
    // email cap (OutboundEmailLimiter) are in place.
    @PostMapping("/pdf/email")
    @ResponseBody
    public ResponseEntity<Map<String, String>> emailPdf(@RequestParam String recipient,
            @CurrentAircraft Aircraft aircraft, Authentication authentication) {
        User user = userRepository.findByUsername(authentication.getName());
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (!emailSender.isConfigured()) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(Map.of("error", "Email sending is not configured on this server."));
        }
        if (recipient == null || !recipient.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            return ResponseEntity.badRequest().body(Map.of("error", "Enter a valid email address."));
        }
        emailLimiter.acquire(user);

        byte[] pdf = pdfExportService.generateDashboardPdf(aircraft, java.time.LocalDate.now(), leadTimesFor(user));
        String filename = "Aviary_Dashboard_" + java.time.LocalDate.now() + ".pdf";
        try {
            emailSender.sendPdf(
                recipient.trim(),
                "Your Aviary maintenance record",
                "Attached is the maintenance record for " + aircraft.getDisplayName() + ".",
                pdf,
                filename);
        } catch (RuntimeException e) {
            log.error("Failed to email dashboard PDF to {}", recipient, e);
            return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(Map.of("error", "Could not send the email. Please try again later."));
        }
        return ResponseEntity.ok(Map.of("status", "sent", "recipient", recipient.trim()));
    }

    // Current-period AeroAPI spend for the logged-in user's own key. Doubles
    // as a validity check -- an invalid key surfaces as a clear 400 here
    // instead of the user waiting for the next scheduled sync to fail.
    @GetMapping("/aeroapi/usage")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> getAeroApiUsage(Authentication authentication) {
        User user = userRepository.findByUsername(authentication.getName());
        String apiKey = user.getAeroApiKey();
        if (apiKey == null || apiKey.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "No AeroAPI key connected"));
        }
        try {
            AeroApiClient.AeroApiUsage usage = aeroApiClient.getUsage(apiKey);
            return ResponseEntity.ok(Map.of(
                "totalCost", usage.totalCost(),
                "totalCalls", usage.totalCalls(),
                "totalFailedCalls", usage.totalFailedCalls()
            ));
        } catch (Exception e) {
            log.warn("AeroAPI usage check failed: {}", e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("error", "Could not verify that key with AeroAPI."));
        }
    }

    // Manual, on-demand poll -- bypasses the interval/hour gate entirely.
    // start/end are optional ISO dates (yyyy-MM-dd) from the "Custom check
    // range" fields; omitted means AeroAPI's own default window. See
    // docs/specs/ADSB_SYNC_SPEC.md and docs/specs/ADSB_DATA_SOURCE.md.
    @PostMapping("/subscription/check-now")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> checkNow(
            @RequestParam(required = false) String start,
            @RequestParam(required = false) String end,
            @CurrentAircraft Aircraft aircraft, Authentication authentication) {
        com.example.AviaryService.entity.Subscription subscription =
            subscriptionRepository.findByAircraft(aircraft).orElse(null);
        if (subscription == null || !subscription.isActive()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Flight sync is not turned on."));
        }
        try {
            java.time.LocalDate startDate = (start == null || start.isBlank()) ? null : java.time.LocalDate.parse(start);
            java.time.LocalDate endDate = (end == null || end.isBlank()) ? null : java.time.LocalDate.parse(end);
            int newCount = flightSyncService.syncNow(subscription, startDate, endDate);
            return ResponseEntity.ok(Map.of("status", "success", "newFlights", newCount));
        } catch (java.time.format.DateTimeParseException e) {
            return ResponseEntity.badRequest().body(Map.of("error", "Invalid date format."));
        } catch (Exception e) {
            log.warn("Manual AeroAPI check failed: {}", e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // See docs/specs/ADSB_SYNC_SPEC.md "Poll interval" -- how often and at what
    // local hour the background poller checks this subscription.
    @PostMapping("/subscription/settings")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> updateSubscriptionSettings(
            @RequestBody Map<String, Object> data, @CurrentAircraft Aircraft aircraft, Authentication authentication) {
        try {
            if (!(data.get("pollIntervalDays") instanceof Number days)
                    || !(data.get("preferredCheckHour") instanceof Number hour)) {
                return ResponseEntity.badRequest().body(Map.of("error", "Pick a check interval and hour."));
            }
            subscriptionService.updateSettings(aircraft, days.intValue(), hour.intValue());
            return ResponseEntity.ok(Map.of("status", "success"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    // Every AeroAPI suggestion ever seen, any status -- an audit trail
    // independent of FlightLog's lifecycle. See docs/planning/CHANGES.md.
    @GetMapping("/flightsuggestions/all")
    @ResponseBody
    public ResponseEntity<List<Map<String, Object>>> getAllFlightSuggestions(@CurrentAircraft Aircraft aircraft) {
        List<Map<String, Object>> result = flightSuggestionRepository.findByAircraftOrderByCreatedAtDesc(aircraft)
            .stream()
            .map(s -> {
                Map<String, Object> m = new HashMap<>();
                m.put("id", s.getId());
                m.put("origin", s.getOrigin());
                m.put("destination", s.getDestination());
                m.put("departureTime", s.getDepartureTime().toString());
                m.put("arrivalTime", s.getArrivalTime().toString());
                m.put("minutesAirborne", s.getMinutesAirborne());
                m.put("status", s.getStatus());
                return m;
            })
            .collect(java.util.stream.Collectors.toList());
        return ResponseEntity.ok(result);
    }

    // AeroAPI-detected flight: turn a suggestion into a real FlightLog row.
    // See docs/specs/ADSB_SYNC_SPEC.md rule 1 -- this is the only thing that ever
    // writes a suggestion to the log book; the poller never does.
    @PostMapping("/flightsuggestions/{id}/accept")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> acceptFlightSuggestion(
            @PathVariable long id, Authentication authentication) {
        User user = userRepository.findByUsername(authentication.getName());
        try {
            FlightLog flightLog = flightSuggestionService.accept(id, user);
            Map<String, Object> response = new HashMap<>();
            response.put("id", flightLog.getId());
            response.put("fromAirport", flightLog.getFromAirport());
            response.put("toAirport", flightLog.getToAirport());
            response.put("hobbsTimeIn", flightLog.getHobbsTimeIn());
            response.put("blockTimeIn", flightLog.getHobbsTimeIn()); // legacy key, remove after 2026-12-31
            response.put("hobbsTimeOut", flightLog.getHobbsTimeOut());
            response.put("blockTimeOut", flightLog.getHobbsTimeOut()); // legacy key, remove after 2026-12-31
            response.put("timeInServiceIn", flightLog.getTimeInServiceIn());
            response.put("timeInServiceOut", flightLog.getTimeInServiceOut());
            response.put("timeInServiceStart", flightLog.getTimeInServiceStart() != null ? flightLog.getTimeInServiceStart().toString() : null);
            response.put("timeInServiceEnd", flightLog.getTimeInServiceEnd() != null ? flightLog.getTimeInServiceEnd().toString() : null);
            response.put("newTimeInService", flightLog.getAircraft().getTimeInServiceHours());
            return ResponseEntity.ok(response);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
        }
    }

    // Permanent for that user -- see docs/specs/ADSB_SYNC_SPEC.md "UX flow".
    @PostMapping("/flightsuggestions/{id}/dismiss")
    @ResponseBody
    public ResponseEntity<Map<String, String>> dismissFlightSuggestion(
            @PathVariable long id, Authentication authentication) {
        User user = userRepository.findByUsername(authentication.getName());
        try {
            flightSuggestionService.dismiss(id, user);
            return ResponseEntity.ok(Map.of("status", "success"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
        }
    }

    // Permanent removal, not the same as dismiss -- see FlightSuggestionService.delete.
    @DeleteMapping("/flightsuggestions/{id}")
    @ResponseBody
    public ResponseEntity<Map<String, String>> deleteFlightSuggestion(
            @PathVariable long id, Authentication authentication) {
        User user = userRepository.findByUsername(authentication.getName());
        try {
            flightSuggestionService.delete(id, user);
            return ResponseEntity.ok(Map.of("status", "success"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
        }
    }

    @PostMapping("/dashboard")
    public ResponseEntity<?> addStatusSheet(
            @RequestBody Map<String, String> data,
            @CurrentAircraft Aircraft aircraft,
            Authentication authentication) {
                
        String item = data.get("item");
        if (item == null || item.isEmpty()) {
            return ResponseEntity.badRequest().body("Item is required");
        }
        for (String value : data.values()) {
            if (value != null && value.length() > Validation.MAX_TEXT) {
                return ResponseEntity.badRequest().body(errorBody(
                    "Entries must be " + Validation.MAX_TEXT + " characters or fewer."));
            }
        }

        String ajax = data.getOrDefault("ajax", "false");
        User user = userRepository.findByUsername(authentication.getName());
        StatusSheetItem statusSheetItem = statusSheetService.addStatusSheet(data, user, aircraft);

        if ("true".equals(ajax)) {
            Map<String, Object> response = new HashMap<>();
            response.put("id", statusSheetItem.getId());
            response.put("item", statusSheetItem.getItem());
            response.put("description", statusSheetItem.getDescription());
            response.put("cycleCalendarValue", statusSheetItem.getCycleCalendarValue());
            response.put("cycleCalendarUnit", statusSheetItem.getCycleCalendarUnit());
            response.put("cycleHours", statusSheetItem.getCycleHours());
            response.put("lastDoneDate", statusSheetItem.getLastDoneDate());
            response.put("lastDoneHours", statusSheetItem.getLastDoneHours());
            response.put("dueDateDate", statusSheetItem.getDueDateDate());
            response.put("dueDateHours", statusSheetItem.getDueDateHours());
            response.put("timeLeft", statusSheetItem.getTimeLeft());
            response.put("isTitle", statusSheetItem.getIsTitle());
            return ResponseEntity.ok(response);
        } else {
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create("/dashboard?aircraft=" + aircraft.getId())).build();
        }
    }

    // One subscription per user. Subscribe needs a registration; unsubscribe
    // and delete need only the authenticated user, so clearing the dashboard
    // tail number can never strand an active subscription. See
    // docs/specs/ADSB_SYNC_SPEC.md.
    @PostMapping("/subscription/subscribe")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> subscribe(@RequestBody Map<String, String> data,
            @CurrentAircraft Aircraft aircraft, Authentication authentication) {
        User user = userRepository.findByUsername(authentication.getName());
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Not authenticated"));
        }
        try {
            com.example.AviaryService.entity.Subscription sub =
                subscriptionService.subscribe(user, aircraft, data.get("registration"));
            return ResponseEntity.ok(Map.of("active", true, "registration", sub.getTailNumber()));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/subscription/unsubscribe")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> unsubscribe(@CurrentAircraft Aircraft aircraft, Authentication authentication) {
        User user = userRepository.findByUsername(authentication.getName());
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Not authenticated"));
        }
        try {
            subscriptionService.unsubscribe(aircraft);
            return ResponseEntity.ok(Map.of("active", false));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @DeleteMapping("/subscription")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> deleteSubscription(@CurrentAircraft Aircraft aircraft, Authentication authentication) {
        User user = userRepository.findByUsername(authentication.getName());
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Not authenticated"));
        }
        try {
            subscriptionService.delete(aircraft);
            return ResponseEntity.ok(Map.of("status", "success"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("error", e.getMessage()));
        }
    }

    @PostMapping("/updateHours")
    @ResponseBody
    public ResponseEntity<Map<String, String>> updateHours(
            @RequestParam(required = false) Double hobbsTimeToAdd,
            @RequestParam(required = false) Double timeInServiceToAdd,
            @RequestParam(required = false) Double newHobbsTime,
            @RequestParam(required = false) Double newTimeInService,
            // Pre-rename names (Block Time). Accepted for one release so a tab still
            // running the old dashboard.js keeps saving. Remove after 2026-12-31.
            @RequestParam(name = "blockTimeToAdd", required = false) Double legacyHobbsTimeToAdd,
            @RequestParam(name = "newBlockTime", required = false) Double legacyNewHobbsTime,
            @CurrentAircraft Aircraft aircraft,
            Authentication authentication) {
        try {
            User user = userRepository.findByUsername(authentication.getName());
            if (user == null) {
                throw new IllegalArgumentException("User not found");
            }
            if (hobbsTimeToAdd == null) hobbsTimeToAdd = legacyHobbsTimeToAdd;
            if (newHobbsTime == null) newHobbsTime = legacyNewHobbsTime;
            hoursService.updateHours(hobbsTimeToAdd, timeInServiceToAdd, newHobbsTime, newTimeInService, aircraft);
            Map<String, String> response = new HashMap<>();
            response.put("status", "success");
            response.put("newHobbsTime", String.valueOf(aircraft.getHobbsTimeHours()));
            response.put("newBlockTime", String.valueOf(aircraft.getHobbsTimeHours())); // legacy key, remove after 2026-12-31
            response.put("newTimeInService", String.valueOf(aircraft.getTimeInServiceHours()));
            return ResponseEntity.ok(response);
            
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
        } catch (Exception e) {
            log.error("Failed to update hours", e);
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", "Could not update hours."));
        }
    }


    @PostMapping("/update/{id}")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> updateStatusSheet(
            @PathVariable Long id,
            @RequestBody StatusSheetItemUpdateDTO updateDTO,
            Authentication authentication) {
        try {
            User user = userRepository.findByUsername(authentication.getName());
            StatusSheetItem saved = statusSheetService.updateStatusSheet(user, id, updateDTO);
            return ResponseEntity.ok(savedRow(saved));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(Map.of("status", "error", "message", e.getMessage()));
        } catch (IllegalArgumentException | java.util.NoSuchElementException e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
        } catch (Exception e) {
            log.error("Failed to update Status Sheet item {}", id, e);
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", "Could not save that change."));
        }
    }


    // The saved row, so the dashboard shows an auto-filled Due Date right away
    // without a reload (spec 007). Same shape for /update and /resetDueToCycle.
    private Map<String, Object> savedRow(StatusSheetItem saved) {
        Map<String, Object> response = new HashMap<>();
        response.put("status", "success");
        response.put("lastDoneDate", saved.getLastDoneDate());
        response.put("lastDoneHours", DueDateAutoFill.displayHours(saved.getLastDoneHours()));
        response.put("dueDateDate", saved.getDueDateDate());
        response.put("dueDateHours", DueDateAutoFill.displayHours(saved.getDueDateHours()));
        response.put("timeLeft", saved.getTimeLeft());
        response.put("warnings", statusSheetService.warningsFor(saved));
        return response;
    }

    // What the "Reset to cycle" choice in the roll-forward box would set.
    @GetMapping("/statusSheet/{id}/cyclePreview")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> cyclePreview(@PathVariable Long id, Authentication authentication) {
        try {
            User user = userRepository.findByUsername(authentication.getName());
            StatusSheetService.CyclePreview p = statusSheetService.cyclePreview(user, id);
            Map<String, Object> body = new HashMap<>();
            body.put("dueDateDate", p.dueDateDate());
            body.put("dueDateHours", p.dueDateHours());
            body.put("canReset", p.canReset());
            body.put("reason", p.reason());
            return ResponseEntity.ok(body);
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (java.util.NoSuchElementException e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
        }
    }

    // "Reset to cycle": Due Date = Last Done + cycle, Last Done unchanged.
    @PostMapping("/resetDueToCycle/{id}")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> resetDueToCycle(@PathVariable Long id, Authentication authentication) {
        try {
            User user = userRepository.findByUsername(authentication.getName());
            return ResponseEntity.ok(savedRow(statusSheetService.resetDueToCycle(user, id)));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("status", "error", "message", e.getMessage()));
        } catch (IllegalArgumentException | java.util.NoSuchElementException e) {
            return ResponseEntity.badRequest().body(Map.of("status", "error", "message", e.getMessage()));
        }
    }

    @DeleteMapping("/delete/{id}")
    @ResponseBody
    public ResponseEntity<Void> deleteStatusSheet(@PathVariable Long id, Authentication authentication) {
        User user = userRepository.findByUsername(authentication.getName());
        try {
            statusSheetService.deleteStatusSheet(user, id);
            return ResponseEntity.ok().build();
        } catch (java.util.NoSuchElementException e) {
            return ResponseEntity.notFound().build();
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
    }

    @DeleteMapping("/deleteOption/{id}")
    @ResponseBody
    public ResponseEntity<String> deleteOption(@PathVariable Long id, Authentication authentication) {
        User user = userRepository.findByUsername(authentication.getName());

        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body("User not authenticated");
        }
        try {
            descriptionOptionService.deleteOption(user, id);
            return ResponseEntity.ok("Option deleted");
        } catch (IllegalArgumentException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(e.getMessage());
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(e.getMessage());
        }
    }

    @PostMapping("/updateOrder")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> updateOrder(@RequestBody List<Long> ids, @CurrentAircraft Aircraft aircraft) {
        try {
            statusSheetService.reorder(aircraft, ids);
            return ResponseEntity.ok(Map.of("status", "success"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(errorBody(e.getMessage()));
        }
    }

    // NEW: GET flight logs (for AJAX if needed)
    @GetMapping("/flightlogs")
    @ResponseBody
    public List<FlightLog> getFlightLogs(@CurrentAircraft Aircraft aircraft) {
        return flightLogService.listFor(aircraft);
    }

    // POST to add flight log
    @PostMapping(value = "/addflightlog", consumes = "application/json")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> addFlightLog(
            @RequestBody FlightLog newLog,
            @RequestParam(required = false, defaultValue = "false") boolean force,
            @CurrentAircraft Aircraft aircraft,
            Authentication authentication) {
        User user = userRepository.findByUsername(authentication.getName());
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(errorBody("User not authenticated"));
        }

        FlightLogService.AddedFlightLog added;
        try {
            added = flightLogService.add(user, aircraft, newLog, force);
        } catch (FlightLogService.InaccurateEntryException e) {
            // Not a hard error: the frontend shows this as a confirm ("Add it
            // anyway?") and resubmits with force=true if the user says yes.
            Map<String, Object> body = new HashMap<>();
            body.put("inaccurate", true);
            body.put("message", e.getMessage());
            return ResponseEntity.status(HttpStatus.CONFLICT).body(body);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(errorBody(e.getMessage()));
        }

        FlightLog savedLog = added.log();
        Map<String, Object> response = new HashMap<>();
        response.put("id", savedLog.getId());
        response.put("fromAirport", savedLog.getFromAirport());
        response.put("toAirport", savedLog.getToAirport());
        response.put("hobbsTimeIn", savedLog.getHobbsTimeIn());
        response.put("blockTimeIn", savedLog.getHobbsTimeIn()); // legacy key, remove after 2026-12-31
        response.put("hobbsTimeOut", savedLog.getHobbsTimeOut());
        response.put("blockTimeOut", savedLog.getHobbsTimeOut()); // legacy key, remove after 2026-12-31
        response.put("hobbsTimeStart", savedLog.getHobbsTimeStart() != null ? savedLog.getHobbsTimeStart().toString() : null);
        response.put("blockTimeStart", savedLog.getHobbsTimeStart() != null ? savedLog.getHobbsTimeStart().toString() : null); // legacy key, remove after 2026-12-31
        response.put("hobbsTimeEnd", savedLog.getHobbsTimeEnd() != null ? savedLog.getHobbsTimeEnd().toString() : null);
        response.put("blockTimeEnd", savedLog.getHobbsTimeEnd() != null ? savedLog.getHobbsTimeEnd().toString() : null); // legacy key, remove after 2026-12-31
        response.put("timeInServiceIn", savedLog.getTimeInServiceIn());
        response.put("timeInServiceOut", savedLog.getTimeInServiceOut());
        response.put("timeInServiceStart", savedLog.getTimeInServiceStart() != null ? savedLog.getTimeInServiceStart().toString() : null);
        response.put("timeInServiceEnd", savedLog.getTimeInServiceEnd() != null ? savedLog.getTimeInServiceEnd().toString() : null);
        response.put("newHobbsTime", added.totals().hobbsTime());
        response.put("newBlockTime", added.totals().hobbsTime()); // legacy key, remove after 2026-12-31
        response.put("newTimeInService", added.totals().timeInService());
        return ResponseEntity.ok(response);
    }

    @PostMapping(value="/logbook/upload-csv", consumes="multipart/form-data")
    @ResponseBody
    public ResponseEntity<Map<String,Object>> uploadCsv(@RequestParam("csvfile") MultipartFile file,
            @CurrentAircraft Aircraft aircraft, Authentication authentication) {
        User user = userRepository.findByUsername(authentication.getName());
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Not authenticated"));
        }

        log.info("Received file: name={}, size={} bytes", file.getOriginalFilename(), file.getSize());

        try (InputStream in = file.getInputStream()) {
            GarminCsvService.CsvParseResult result = garminCsvService.parse(in, aircraft);
            return result.ok()
                ? ResponseEntity.ok(result.body())
                : ResponseEntity.badRequest().body(result.body());
        } catch (IOException e) {
            log.error("Failed to read CSV file: {}", e.getMessage());
            return ResponseEntity.badRequest().body(Map.of("error", "Could not read the uploaded file"));
        }
    }

    private static Map<String, Object> errorBody(String message) {
        Map<String, Object> body = new HashMap<>();
        body.put("status", "error");
        body.put("message", message);
        return body;
    }

    // POST: what the add row's Due Date should show (spec 010). Calculates
    // only; nothing is saved. @CurrentAircraft is ownership-checked and only
    // used for the "above Time in Service" note.
    @PostMapping(value = "/statusSheet/addRowResolve", consumes = "application/json")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> addRowResolve(
            @RequestBody Map<String, Object> body,
            @CurrentAircraft Aircraft aircraft) {
        try {
            StatusSheetService.AddRowResolved r = statusSheetService.resolveAddRow(aircraft, body);
            Map<String, Object> out = new HashMap<>();
            out.put("dueDateDate", r.dueDateDate());
            out.put("dueDateAuto", r.dueDateAuto());
            out.put("dueDateHours", r.dueDateHours());
            out.put("dueHoursAuto", r.dueHoursAuto());
            out.put("lastDoneHours", r.lastDoneHours());
            out.put("warnings", r.warnings());
            return ResponseEntity.ok(out);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(errorBody(e.getMessage()));
        }
    }

    // GET: what the "When was this done?" box shows (spec 008). Without params:
    // what it starts with. With doneDate / doneHours: the next Due Date for them.
    @GetMapping("/statusSheet/{id}/completePreview")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> completePreview(
            @PathVariable Long id,
            @RequestParam(required = false) String doneDate,
            @RequestParam(required = false) String doneHours,
            Authentication authentication) {
        try {
            User user = userRepository.findByUsername(authentication.getName());
            StatusSheetService.CompletePreview p = statusSheetService.completePreview(user, id, doneDate, doneHours);
            Map<String, Object> out = new HashMap<>();
            out.put("hasCalendar", p.hasCalendar());
            out.put("hasHours", p.hasHours());
            out.put("doneDate", p.doneDate());
            out.put("doneHours", p.doneHours());
            out.put("nextDueDate", p.nextDueDate());
            out.put("nextDueHours", p.nextDueHours());
            out.put("expectedDueDate", p.expectedDueDate());
            out.put("expectedDueHours", p.expectedDueHours());
            out.put("canSave", p.canSave());
            out.put("reason", p.reason());
            return ResponseEntity.ok(out);
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(errorBody("You do not own this row"));
        } catch (java.util.NoSuchElementException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(errorBody("Row not found"));
        }
    }

    // POST: complete maintenance on a row. See StatusSheetService.completeMaintenance.
    @PostMapping("/completeMaintenance/{id}")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> completeMaintenance(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, String> body,
            Authentication authentication) {
        User user = userRepository.findByUsername(authentication.getName());
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(errorBody("User not authenticated"));
        }
        // Spec 008: the "When was this done?" box sends the chosen values and
        // the Due Date it was opened with. An empty body is an older cached
        // dashboard.js: keep its today-based behavior until it reloads.
        if (body != null && !body.isEmpty()) {
            try {
                StatusSheetItem saved = statusSheetService.completeMaintenance(user, id,
                    body.get("doneDate"), body.get("doneHours"),
                    body.get("expectedDueDate"), body.get("expectedDueHours"));
                Map<String, Object> resp = savedRow(saved);
                resp.put("lastDone", java.util.stream.Stream.of(saved.getLastDoneDate(), DueDateAutoFill.displayHours(saved.getLastDoneHours()))
                    .filter(s -> s != null && !s.isEmpty()).collect(java.util.stream.Collectors.joining(" ")));
                resp.put("dueDate", java.util.stream.Stream.of(saved.getDueDateDate(), DueDateAutoFill.displayHours(saved.getDueDateHours()))
                    .filter(s -> s != null && !s.isEmpty()).collect(java.util.stream.Collectors.joining(" ")));
                return ResponseEntity.ok(resp);
            } catch (StatusSheetService.RowChangedException e) {
                return ResponseEntity.status(HttpStatus.CONFLICT).body(errorBody(e.getMessage()));
            } catch (java.util.NoSuchElementException e) {
                return ResponseEntity.status(HttpStatus.NOT_FOUND).body(errorBody("Row not found"));
            } catch (SecurityException e) {
                return ResponseEntity.status(HttpStatus.FORBIDDEN).body(errorBody("You do not own this row"));
            } catch (IllegalArgumentException e) {
                return ResponseEntity.badRequest().body(errorBody(e.getMessage()));
            }
        }
        StatusSheetService.CompletedMaintenance done;
        try {
            done = statusSheetService.completeMaintenance(user, id);
        } catch (java.util.NoSuchElementException e) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(errorBody("Row not found"));
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(errorBody("You do not own this row"));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(errorBody(e.getMessage()));
        }

        Map<String, Object> resp = new HashMap<>();
        resp.put("status", "ok");
        resp.put("lastDone", done.lastDone());
        resp.put("dueDate", done.dueDate());
        resp.put("timeLeft", done.timeLeft());
        return ResponseEntity.ok(resp);
    }

    // POST to add a custom description option directly (before any row uses it)
    @PostMapping(value = "/addDescriptionOption", consumes = "application/json")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> addDescriptionOption(
            @RequestBody Map<String, String> body, Authentication authentication) {
        User user = userRepository.findByUsername(authentication.getName());
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(errorBody("User not authenticated"));
        }

        try {
            DescriptionOption saved = descriptionOptionService.addOption(user, body == null ? null : body.get("option"));
            Map<String, Object> resp = new HashMap<>();
            resp.put("status", "ok");
            resp.put("id", saved.getId());
            resp.put("option", saved.getOption());
            return ResponseEntity.ok(resp);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.badRequest().body(errorBody(e.getMessage()));
        }
    
    }

    // DELETE flight log
    @DeleteMapping("/deleteflightlog/{id}")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> deleteFlightLog(@PathVariable Long id, Authentication authentication) {
        try {
            User user = userRepository.findByUsername(authentication.getName());
            FlightLogService.HourTotals totals = flightLogService.delete(user, id);

            Map<String, Object> response = new HashMap<>();
            response.put("status", "success");
            response.put("newHobbsTime", totals.hobbsTime());
            response.put("newBlockTime", totals.hobbsTime()); // legacy key, remove after 2026-12-31
            response.put("newTimeInService", totals.timeInService());
            return ResponseEntity.ok(response);
        } catch (SecurityException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(null);
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(null);
        }
    }

    // Superseded by HoursService.recomputeChain, which does the same
    // baseline-floor job but also keeps every individual log's Out/In
    // accurate by real flight time instead of just tracking the max.

    // Drops blank entries and any custom option that duplicates a built-in
    // (case-insensitive). Self-heals legacy bad rows on first dashboard load
    // after this fix ships.

    

    // The owner's alert lead times: which items are DUE SOON in the PDF, the
    // same values the dashboard's amber pills use (spec 013).
    private com.example.AviaryService.services.alerts.LeadTimes leadTimesFor(User user) {
        return com.example.AviaryService.services.alerts.LeadTimes.of(
            alertPreferenceRepository.findByUser(user).orElse(null));
    }
}
