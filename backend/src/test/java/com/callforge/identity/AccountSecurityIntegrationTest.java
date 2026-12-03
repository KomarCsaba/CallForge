package com.callforge.identity;

import com.callforge.support.Fixtures;
import com.callforge.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class AccountSecurityIntegrationTest extends IntegrationTest {

    private static final String PASSWORD = "correct-horse-battery";

    @Autowired MockMvc mvc;

    private Cookie signup(String email) throws Exception {
        return mvc.perform(post("/api/v1/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
                        {"email":"%s","password":"%s","fullName":"Anna","workspaceName":"Kft."}""".formatted(email, PASSWORD)))
                .andExpect(status().isCreated()).andReturn().getResponse().getCookie("CALLFORGE_SESSION");
    }

    private MvcResult login(String email, String password, MockHttpSession session) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").session(session).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password))).andReturn();
    }

    @Test
    void repeatedFailuresLockTheAddressEvenForTheRightPassword() throws Exception {
        String email = Fixtures.uniqueEmail();
        signup(email);
        for (int i = 0; i < 5; i++) {
            assertThat(login(email, "wrong-password", new MockHttpSession()).getResponse().getStatus()).isEqualTo(401);
        }
        mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("account-locked"))
                .andExpect(header().exists("Retry-After"));
        // Unknown addresses lock the same way, so lockout does not reveal which accounts exist.
        String unknown = Fixtures.uniqueEmail();
        for (int i = 0; i < 5; i++) login(unknown, "x-password", new MockHttpSession());
        assertThat(login(unknown, "x-password", new MockHttpSession()).getResponse().getStatus()).isEqualTo(429);
    }

    @Test
    void twoFactorEnrolmentAndLogin() throws Exception {
        String email = Fixtures.uniqueEmail();
        Cookie cookie = signup(email);

        String secret = JsonPath.read(mvc.perform(post("/api/v1/me/2fa/setup").cookie(cookie).with(csrf()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.otpauthUri").value(org.hamcrest.Matchers.startsWith("otpauth://totp/CallForge:")))
                .andReturn().getResponse().getContentAsString(), "$.secret");
        mvc.perform(post("/api/v1/me/2fa/enable").cookie(cookie).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"000000\"}")).andExpect(status().isBadRequest());
        String code = Totp.generate(Totp.Base32.decode(secret), Instant.now().getEpochSecond() / Totp.STEP_SECONDS);
        List<String> recovery = JsonPath.read(mvc.perform(post("/api/v1/me/2fa/enable").cookie(cookie).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"%s\"}".formatted(code)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(), "$.codes");
        assertThat(recovery).hasSize(10).allMatch(c -> c.matches("[A-Z2-9]{5}-[A-Z2-9]{5}"));
        mvc.perform(get("/api/v1/me/security").cookie(cookie))
                .andExpect(jsonPath("$.twoFactorEnabled").value(true)).andExpect(jsonPath("$.recoveryCodesRemaining").value(10));

        // The password alone no longer signs in.
        MvcResult first = login(email, PASSWORD, new MockHttpSession());
        assertThat(JsonPath.<Boolean>read(first.getResponse().getContentAsString(), "$.mfaRequired")).isTrue();
        Cookie pending = first.getResponse().getCookie("CALLFORGE_SESSION");
        mvc.perform(get("/api/v1/me").cookie(pending)).andExpect(status().isUnauthorized());
        // The code used for enrolment cannot be replayed.
        mvc.perform(post("/api/v1/auth/login/mfa").cookie(pending).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\"}".formatted(code))).andExpect(status().isUnauthorized());
        MvcResult done = mvc.perform(post("/api/v1/auth/login/mfa").cookie(pending).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recoveryCode\":\"%s\"}".formatted(recovery.getFirst().toLowerCase())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.email").value(email)).andReturn();
        Cookie session = done.getResponse().getCookie("CALLFORGE_SESSION");
        assertThat(session.getValue()).as("session id changes on login").isNotEqualTo(pending.getValue());
        mvc.perform(get("/api/v1/me").cookie(session)).andExpect(status().isOk());

        // A recovery code works once.
        Cookie again = login(email, PASSWORD, new MockHttpSession()).getResponse().getCookie("CALLFORGE_SESSION");
        mvc.perform(post("/api/v1/auth/login/mfa").cookie(again).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"recoveryCode\":\"%s\"}".formatted(recovery.getFirst()))).andExpect(status().isUnauthorized());

        mvc.perform(get("/api/v1/me/security-events").cookie(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].action").value(org.hamcrest.Matchers.hasItems(
                        "auth.2fa_enabled", "auth.recovery_code_used", "auth.login", "auth.mfa_failed")));
    }

    @Test
    void mfaStepWithoutPasswordStepIsRejected() throws Exception {
        mvc.perform(post("/api/v1/auth/login/mfa").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"123456\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void changingThePasswordNeedsTheCurrentOne() throws Exception {
        String email = Fixtures.uniqueEmail();
        Cookie cookie = signup(email);
        mvc.perform(post("/api/v1/me/password").cookie(cookie).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"nope-nope-nope\",\"newPassword\":\"a-brand-new-password\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/v1/me/password").cookie(cookie).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"currentPassword\":\"%s\",\"newPassword\":\"a-brand-new-password\"}".formatted(PASSWORD)))
                .andExpect(status().isNoContent());
        assertThat(login(email, PASSWORD, new MockHttpSession()).getResponse().getStatus()).isEqualTo(401);
        assertThat(login(email, "a-brand-new-password", new MockHttpSession()).getResponse().getStatus()).isEqualTo(200);
    }
}
