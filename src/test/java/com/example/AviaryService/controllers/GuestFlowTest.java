package com.example.AviaryService.controllers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import com.example.AviaryService.entity.User;
import com.example.AviaryService.repositories.AircraftRepository;
import com.example.AviaryService.repositories.FlightLogRepository;
import com.example.AviaryService.repositories.StatusSheetItemRepository;
import com.example.AviaryService.repositories.UserRepository;
import com.example.AviaryService.services.account.GuestService;

// specs/001-guest-sandbox: try Aviary with no account, keep it by registering.
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class GuestFlowTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository userRepository;
    @Autowired AircraftRepository aircraftRepository;
    @Autowired FlightLogRepository flightLogRepository;
    @Autowired StatusSheetItemRepository statusSheetItemRepository;
    @Autowired GuestService guestService;

    private MockHttpSession startGuest() throws Exception {
        MvcResult r = mvc.perform(post("/guest/start").with(csrf()).with(req -> { req.setRemoteAddr("10.9." + System.nanoTime() % 250 + ".1"); return req; }))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/dashboard?welcome"))
                .andReturn();
        return (MockHttpSession) r.getRequest().getSession(false);
    }

    private User guestOf(MockHttpSession session) {
        var ctx = (org.springframework.security.core.context.SecurityContext) session
                .getAttribute("SPRING_SECURITY_CONTEXT");
        return userRepository.findByUsername(ctx.getAuthentication().getName());
    }

    @Test
    void loginPageOffersGuestButton() throws Exception {
        mvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Try Aviary without an account")));
    }

    @Test
    void guestGetsSampleAircraftAndDashboard() throws Exception {
        MockHttpSession session = startGuest();
        User guest = guestOf(session);
        assertNotNull(guest);
        assertTrue(guest.isGuest());
        assertTrue(guest.getUsername().startsWith("guest-"));
        assertTrue(guest.getGuestExpiresAt().isAfter(Instant.now().plusSeconds(6 * 24 * 3600)));
        assertEquals(1, aircraftRepository.findAll().stream().filter(a -> a.getUser().getId() == guest.getId()).count());
        assertFalse(flightLogRepository.findAll().stream().noneMatch(f -> f.getUser().getId() == guest.getId()));

        mvc.perform(get("/dashboard").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("guest-banner")));
    }

    @Test
    void guestIsBlockedFromPaidAndOutsideFeatures() throws Exception {
        MockHttpSession session = startGuest();
        mvc.perform(post("/subscription/subscribe").session(session).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(post("/pdf/email").session(session).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(get("/alerts/recipients").session(session).accept(MediaType.APPLICATION_JSON))
                .andExpect(status().isForbidden());
        mvc.perform(post("/aircraft").session(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"tailNumber\":\"N9GG\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/account/connections").session(session).accept(MediaType.TEXT_HTML))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/register?fromGuest"));
        mvc.perform(post("/updateUserInfo").session(session).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"aeroApiKey\":\"abc123\"}"))
                .andExpect(result -> assertTrue(result.getResponse().getStatus() >= 400));
    }

    @Test
    void normalUserIsNotBlocked() throws Exception {
        User u = new User("regular-" + System.nanoTime(), "x");
        userRepository.save(u);
        mvc.perform(get("/alerts/recipients").with(user(u.getUsername())).accept(MediaType.APPLICATION_JSON))
                .andExpect(result -> assertTrue(result.getResponse().getStatus() != 403));
    }

    @Test
    void registeringAsGuestKeepsTheSandbox() throws Exception {
        MockHttpSession session = startGuest();
        User guest = guestOf(session);
        long id = guest.getId();
        long logs = flightLogRepository.findAll().stream().filter(f -> f.getUser().getId() == id).count();

        mvc.perform(get("/register").session(session))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("keep everything")));
        String name = "pilot" + (System.nanoTime() % 100000);
        mvc.perform(post("/register").session(session).with(csrf())
                .param("username", name).param("password", "correct-horse"))
                .andExpect(redirectedUrl("/dashboard?accountCreated"));

        User converted = userRepository.findById(id).orElseThrow();
        assertEquals(name, converted.getUsername());
        assertFalse(converted.isGuest());
        assertNull(converted.getGuestExpiresAt());
        assertEquals(logs, flightLogRepository.findAll().stream().filter(f -> f.getUser().getId() == id).count());
        mvc.perform(get("/dashboard").session(session))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("class=\"guest-banner\""))));
    }

    @Test
    void guestPrefixIsReservedForGuests() throws Exception {
        mvc.perform(post("/register").with(csrf()).param("username", "guest-abc").param("password", "correct-horse"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("kept for guests")));
    }

    @Test
    void expiredGuestsArePurgedWithAllTheirRows() throws Exception {
        MockHttpSession session = startGuest();
        User guest = guestOf(session);
        long id = guest.getId();
        guest.setGuestExpiresAt(Instant.now().minusSeconds(60));
        userRepository.saveAndFlush(guest);

        User keeper = new User("keeper-" + System.nanoTime(), "x");
        userRepository.saveAndFlush(keeper);

        int removed = guestService.purgeExpired();
        assertTrue(removed >= 1);
        assertTrue(userRepository.findById(id).isEmpty());
        assertTrue(userRepository.findById(keeper.getId()).isPresent());
        assertTrue(aircraftRepository.findAll().stream().noneMatch(a -> a.getUser().getId() == id));
        assertTrue(statusSheetItemRepository.findAll().stream().noneMatch(s -> s.getUser() != null && s.getUser().getId() == id));
    }

    @Test
    void guestsStayOutOfPublicStats() throws Exception {
        long users = userRepository.countAccounts();
        long planes = aircraftRepository.countOwnedByAccounts();
        long flights = flightLogRepository.countOwnedByAccounts();
        Double hours = flightLogRepository.sumHoursFlown();
        long week = userRepository.countByCreatedAtAfter(Instant.now().minusSeconds(3600));
        startGuest();
        assertEquals(users, userRepository.countAccounts());
        assertEquals(planes, aircraftRepository.countOwnedByAccounts());
        assertEquals(flights, flightLogRepository.countOwnedByAccounts());
        assertEquals(hours, flightLogRepository.sumHoursFlown());
        assertEquals(week, userRepository.countByCreatedAtAfter(Instant.now().minusSeconds(3600)));
    }

    @Test
    void guestStartIsRateLimitedPerAddress() throws Exception {
        for (int i = 0; i < 5; i++) {
            mvc.perform(post("/guest/start").with(csrf()).with(req -> { req.setRemoteAddr("10.250.250.250"); return req; }))
                    .andExpect(redirectedUrl("/dashboard?welcome"));
        }
        mvc.perform(post("/guest/start").with(csrf()).with(req -> { req.setRemoteAddr("10.250.250.250"); return req; }))
                .andExpect(redirectedUrl("/login?guestLimit"));
    }
}
