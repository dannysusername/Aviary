package com.example.AviaryService.controllers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import com.example.AviaryService.entity.User;
import com.example.AviaryService.repositories.UserRepository;
import com.example.AviaryService.services.messaging.EmailSender;

// specs/002-forgot-password
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PasswordResetFlowTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository userRepository;
    @Autowired PasswordEncoder passwordEncoder;
    @MockitoBean EmailSender emailSender;

    private User pilot;

    @BeforeEach
    void setUp() {
        when(emailSender.isConfigured()).thenReturn(true);
        pilot = new User("resetme" + System.nanoTime() % 100000, passwordEncoder.encode("old-password"));
        pilot.setRecoveryEmail("pilot@example.com");
        userRepository.save(pilot);
    }

    private String ip() {
        return "10.77." + (System.nanoTime() % 250) + "." + (System.nanoTime() % 250);
    }

    private String requestAndCaptureToken(String account) throws Exception {
        mvc.perform(post("/forgot").with(csrf()).param("account", account)
                .with(r -> { r.setRemoteAddr(ip()); return r; }))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("If that account exists")));
        ArgumentCaptor<String> body = ArgumentCaptor.forClass(String.class);
        verify(emailSender).send(eq("pilot@example.com"), anyString(), body.capture());
        Matcher m = Pattern.compile("/reset\\?token=([A-Za-z0-9_-]+)").matcher(body.getValue());
        assertTrue(m.find());
        return m.group(1);
    }

    @Test
    void everyLinkOnTheLoginPageGoesSomewhere() throws Exception {
        String html = mvc.perform(get("/login")).andReturn().getResponse().getContentAsString();
        Matcher a = Pattern.compile("<a(\\s[^>]*)?>").matcher(html);
        int links = 0;
        while (a.find()) {
            links++;
            assertTrue(a.group().contains("href="), "dead link: " + a.group());
        }
        assertTrue(links >= 2);
        assertTrue(html.contains("/forgot"));
        assertFalse(html.contains("google-signin-btn"));
    }

    @Test
    void forgotPageIsPublic() throws Exception {
        mvc.perform(get("/forgot")).andExpect(status().isOk());
    }

    @Test
    void resetByUsernameSetsNewPasswordOnce() throws Exception {
        String token = requestAndCaptureToken(pilot.getUsername());
        mvc.perform(get("/reset").param("token", token))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("New password")));
        mvc.perform(post("/reset").with(csrf()).param("token", token).param("password", "new-password-1"))
                .andExpect(redirectedUrl("/login?reset"));
        User after = userRepository.findById(pilot.getId()).orElseThrow();
        assertTrue(passwordEncoder.matches("new-password-1", after.getPassword()));

        mvc.perform(post("/reset").with(csrf()).param("token", token).param("password", "another-one-2"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("already used")));
    }

    @Test
    void resetByEmailWorksToo() throws Exception {
        String token = requestAndCaptureToken("PILOT@example.com");
        assertFalse(token.isEmpty());
    }

    @Test
    void unknownAccountGetsSameAnswerAndNoMail() throws Exception {
        mvc.perform(post("/forgot").with(csrf()).param("account", "nobody-here")
                .with(r -> { r.setRemoteAddr(ip()); return r; }))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("If that account exists")));
        verify(emailSender, never()).send(anyString(), anyString(), anyString());
    }

    @Test
    void badTokenAndShortPasswordAreRefused() throws Exception {
        mvc.perform(get("/reset").param("token", "not-a-real-token"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("doesn't work")));
        String token = requestAndCaptureToken(pilot.getUsername());
        mvc.perform(post("/reset").with(csrf()).param("token", token).param("password", "short"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("8-72")));
    }

    @Test
    void registerTakesOptionalRecoveryEmailAndAccountPageSavesIt() throws Exception {
        String name = "withmail" + System.nanoTime() % 100000;
        mvc.perform(post("/register").with(csrf()).param("username", name).param("password", "correct-horse")
                .param("recoveryEmail", "me@example.org"))
                .andExpect(redirectedUrl("/login"));
        assertEquals("me@example.org", userRepository.findByUsername(name).getRecoveryEmail());

        mvc.perform(post("/account/recovery-email").with(csrf()).with(user(name)).param("email", "new@example.org"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Saved")));
        assertEquals("new@example.org", userRepository.findByUsername(name).getRecoveryEmail());
        mvc.perform(post("/account/recovery-email").with(csrf()).with(user(name)).param("email", "nope"))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("doesn't look like")));
    }
}
