package com.example.AviaryService.controllers;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

// specs/003-public-landing
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LandingPageTest {

    @Autowired MockMvc mvc;

    @Test
    void signedOutVisitorSeesLandingPage() throws Exception {
        mvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(content().string(org.hamcrest.Matchers.containsString("Try it without an account")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("/guest/start")))
                .andExpect(content().string(org.hamcrest.Matchers.containsString("_csrf")));
    }

    @Test
    void signedInOwnerGoesToDashboard() throws Exception {
        mvc.perform(get("/").with(user("someone")))
                .andExpect(redirectedUrl("/dashboard"));
    }

    @Test
    void otherPagesStillNeedLogin() throws Exception {
        mvc.perform(get("/dashboard"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("http://localhost/login"));
    }
}
