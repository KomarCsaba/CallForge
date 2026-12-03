package com.callforge.workspace;

import com.callforge.support.Fixtures;
import com.callforge.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import jakarta.servlet.http.Cookie;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP-level checks: authentication, CSRF, workspace isolation and role permissions. */
@AutoConfigureMockMvc
class ApiSecurityTest extends IntegrationTest {

    @Autowired MockMvc mvc;

    record Session(Cookie http, String workspaceId) {
    }

    private Session signup() throws Exception {
        MvcResult result = mvc.perform(post("/api/v1/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"correct-horse-battery","fullName":"Owner","workspaceName":"Kft."}
                                """.formatted(Fixtures.uniqueEmail())))
                .andExpect(status().isCreated()).andReturn();
        String ws = JsonPath.read(result.getResponse().getContentAsString(), "$.workspaces[0].id");
        return new Session(result.getResponse().getCookie("CALLFORGE_SESSION"), ws);
    }

    private String createLead(Session s) throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/leads").cookie(s.http()).with(csrf())
                        .header(WorkspaceAccess.HEADER, s.workspaceId()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"companyName\":\"Secret Kft.\",\"phone\":\"+36301234567\"}"))
                .andExpect(status().isCreated()).andReturn();
        return JsonPath.read(r.getResponse().getContentAsString(), "$.id");
    }

    @Test
    void sessionCookieIsHardened() throws Exception {
        Cookie cookie = signup().http();
        org.assertj.core.api.Assertions.assertThat(cookie.isHttpOnly()).isTrue();
        org.assertj.core.api.Assertions.assertThat(cookie.getAttribute("SameSite")).isEqualTo("Lax");
    }

    @Test
    void publicCapabilityLinksNeedNoSessionButAValidToken() throws Exception {
        mvc.perform(get("/api/v1/public/proposals/this-token-does-not-exist-anywhere")).andExpect(status().isNotFound());
        // Decisions are still CSRF-protected like every other state-changing request.
        mvc.perform(post("/api/v1/public/proposals/this-token-does-not-exist-anywhere/accept")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"versionNo\":1,\"name\":\"X\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void anonymousRequestsAreRejected() throws Exception {
        mvc.perform(get("/api/v1/me")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("unauthenticated"));
    }

    @Test
    void mutatingRequestsRequireCsrfToken() throws Exception {
        Session s = signup();
        mvc.perform(post("/api/v1/leads").cookie(s.http()).header(WorkspaceAccess.HEADER, s.workspaceId())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"companyName\":\"X\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void loginWithWrongPasswordFails() throws Exception {
        String email = Fixtures.uniqueEmail();
        mvc.perform(post("/api/v1/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","password":"correct-horse-battery","fullName":"A","workspaceName":"B"}""".formatted(email)))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"wrong-password\"}".formatted(email)))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"correct-horse-battery\"}".formatted(email.toUpperCase())))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.email").value(email))
                .andExpect(jsonPath("$.mfaRequired").value(false));
    }

    @Test
    void workspacesAreIsolated() throws Exception {
        Session alice = signup();
        Session mallory = signup();
        String aliceLead = createLead(alice);

        // Using someone else's workspace id is refused outright.
        mvc.perform(get("/api/v1/leads").cookie(mallory.http()).header(WorkspaceAccess.HEADER, alice.workspaceId()))
                .andExpect(status().isForbidden());
        // A lead id from another workspace does not exist in your own.
        mvc.perform(get("/api/v1/leads/" + aliceLead).cookie(mallory.http())
                        .header(WorkspaceAccess.HEADER, mallory.workspaceId()))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/leads").cookie(mallory.http()).header(WorkspaceAccess.HEADER, mallory.workspaceId()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(0));
        mvc.perform(get("/api/v1/leads").cookie(alice.http()).header(WorkspaceAccess.HEADER, alice.workspaceId()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].phone").value("+36301234567"));
    }

    @Test
    void missingWorkspaceHeaderIsABadRequest() throws Exception {
        Session s = signup();
        mvc.perform(get("/api/v1/leads").cookie(s.http())).andExpect(status().isBadRequest());
    }

    @Test
    void viewersCannotCreateCampaigns() throws Exception {
        Session owner = signup();
        Session viewer = signup();
        String viewerEmail = JsonPath.read(mvc.perform(get("/api/v1/me").cookie(viewer.http()))
                .andReturn().getResponse().getContentAsString(), "$.user.email");
        mvc.perform(post("/api/v1/workspace/members").cookie(owner.http()).with(csrf())
                        .header(WorkspaceAccess.HEADER, owner.workspaceId()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"role\":\"VIEWER\"}".formatted(viewerEmail)))
                .andExpect(status().isCreated());

        mvc.perform(post("/api/v1/campaigns").cookie(viewer.http()).with(csrf())
                        .header(WorkspaceAccess.HEADER, owner.workspaceId()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Nope\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/campaigns").cookie(viewer.http()).header(WorkspaceAccess.HEADER, owner.workspaceId()))
                .andExpect(status().isOk());
    }
}
