package com.callforge.platform;

import com.callforge.support.Fixtures;
import com.callforge.support.IntegrationTest;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
class PlatformIntegrationTest extends IntegrationTest {

    private static final String PASSWORD = "correct-horse-battery";

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;

    private record Account(Cookie cookie, UUID userId, UUID workspaceId) {
    }

    private Account signup(String email) throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/signup").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("""
                {"email":"%s","password":"%s","fullName":"Anna","workspaceName":"Platform Kft."}""".formatted(email, PASSWORD))).andReturn();
        if (r.getResponse().getStatus() == 409) return login(email);
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        String json = r.getResponse().getContentAsString();
        return new Account(r.getResponse().getCookie("CALLFORGE_SESSION"), UUID.fromString(JsonPath.read(json, "$.user.id")),
                UUID.fromString(JsonPath.read(json, "$.workspaces[0].id")));
    }

    private Account login(String email) throws Exception {
        MvcResult r = mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD))).andReturn();
        assertThat(r.getResponse().getStatus()).as(r.getResponse().getContentAsString()).isEqualTo(200);
        Cookie cookie = r.getResponse().getCookie("CALLFORGE_SESSION");
        String me = mvc.perform(get("/api/v1/me").cookie(cookie)).andReturn().getResponse().getContentAsString();
        return new Account(cookie, UUID.fromString(JsonPath.read(me, "$.user.id")), UUID.fromString(JsonPath.read(me, "$.workspaces[0].id")));
    }

    private Account operator() throws Exception {
        return signup(OPERATOR_EMAIL);
    }

    @Test
    void onlyOperatorsSeeTheConsole() throws Exception {
        Account customer = signup(Fixtures.uniqueEmail());
        mvc.perform(get("/api/v1/platform/overview").cookie(customer.cookie())).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/me").cookie(customer.cookie())).andExpect(jsonPath("$.platformOperator").value(false));

        Account op = operator();
        mvc.perform(get("/api/v1/me").cookie(op.cookie())).andExpect(jsonPath("$.platformOperator").value(true));
        mvc.perform(get("/api/v1/platform/overview").cookie(op.cookie())).andExpect(status().isOk())
                .andExpect(jsonPath("$.callsByDay.length()").value(30));
        mvc.perform(get("/api/v1/platform/health").cookie(op.cookie())).andExpect(status().isOk())
                .andExpect(jsonPath("$.schemaVersion").value(org.hamcrest.Matchers.matchesPattern("\\d+")));
        mvc.perform(get("/api/v1/platform/users").param("q", OPERATOR_EMAIL).cookie(op.cookie()))
                .andExpect(jsonPath("$.items[0].operator").value(true));
    }

    @Test
    void suspendingAWorkspaceLocksOutItsMembersAndIsAudited() throws Exception {
        Account customer = signup(Fixtures.uniqueEmail());
        Account op = operator();
        String ws = customer.workspaceId().toString();
        mvc.perform(get("/api/v1/leads").header("X-Workspace-Id", ws).cookie(customer.cookie())).andExpect(status().isOk());

        mvc.perform(post("/api/v1/platform/workspaces/{id}/suspend", ws).cookie(op.cookie()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Unpaid invoices\"}")).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/leads").header("X-Workspace-Id", ws).cookie(customer.cookie()))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("workspace-suspended"));
        mvc.perform(get("/api/v1/me").cookie(customer.cookie())).andExpect(jsonPath("$.workspaces[0].suspendedAt").isNotEmpty());
        mvc.perform(get("/api/v1/platform/workspaces").param("suspended", "true").param("q", "Platform").cookie(op.cookie()))
                .andExpect(jsonPath("$.items[?(@.id == '%s')].suspendedReason".formatted(ws)).value("Unpaid invoices"));

        mvc.perform(post("/api/v1/platform/workspaces/{id}/reactivate", ws).cookie(op.cookie()).with(csrf())).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/leads").header("X-Workspace-Id", ws).cookie(customer.cookie())).andExpect(status().isOk());

        // The customer can see in their own audit log what the operators did.
        String log = mvc.perform(get("/api/v1/audit-events").header("X-Workspace-Id", ws).cookie(customer.cookie()))
                .andReturn().getResponse().getContentAsString();
        assertThat(log).contains("platform.workspace_suspended").contains("platform.workspace_reactivated");
    }

    @Test
    void disablingAnAccountEndsItsSessionsAndBlocksLogin() throws Exception {
        String email = Fixtures.uniqueEmail();
        Account customer = signup(email);
        Account op = operator();
        mvc.perform(post("/api/v1/platform/users/{id}/disable", op.userId()).cookie(op.cookie()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}")).andExpect(status().isBadRequest());

        mvc.perform(post("/api/v1/platform/users/{id}/disable", customer.userId()).cookie(op.cookie()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Spam calls\"}")).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/me").cookie(customer.cookie())).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/login").with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, PASSWORD)))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("account-disabled"));

        mvc.perform(post("/api/v1/platform/users/{id}/enable", customer.userId()).cookie(op.cookie()).with(csrf()))
                .andExpect(status().isNoContent());
        login(email);
        mvc.perform(get("/api/v1/platform/operator-log").cookie(op.cookie()))
                .andExpect(jsonPath("$.items[0].action").value("platform.user_enabled"));
    }

    @Test
    void featureFlagsCanBeOverriddenPerWorkspace() throws Exception {
        Account customer = signup(Fixtures.uniqueEmail());
        Account op = operator();
        String ws = customer.workspaceId().toString();
        mvc.perform(get("/api/v1/workspace/features").header("X-Workspace-Id", ws).cookie(customer.cookie()))
                .andExpect(jsonPath("$.AUTOMATIONS").value(true));

        mvc.perform(put("/api/v1/platform/workspaces/{id}/features/AUTOMATIONS", ws).cookie(op.cookie()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":false}")).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/workspace/features").header("X-Workspace-Id", ws).cookie(customer.cookie()))
                .andExpect(jsonPath("$.AUTOMATIONS").value(false)).andExpect(jsonPath("$.PROPOSALS").value(true));
        mvc.perform(post("/api/v1/automations").header("X-Workspace-Id", ws).cookie(customer.cookie()).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"name":"x","enabled":true,"trigger":"PROPOSAL_VIEWED","conditions":[],
                                 "actions":[{"type":"NOTIFY","params":{"message":"hi"}}]}"""))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("feature-disabled"));

        mvc.perform(put("/api/v1/platform/workspaces/{id}/features/AUTOMATIONS", ws).cookie(op.cookie()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("{\"enabled\":null}")).andExpect(status().isNoContent());
        mvc.perform(get("/api/v1/workspace/features").header("X-Workspace-Id", ws).cookie(customer.cookie()))
                .andExpect(jsonPath("$.AUTOMATIONS").value(true));
    }

    @Test
    void usersReportProblemsAndOperatorsResolveThem() throws Exception {
        Account customer = signup(Fixtures.uniqueEmail());
        Account stranger = signup(Fixtures.uniqueEmail());
        Account op = operator();
        mvc.perform(post("/api/v1/support/tickets").cookie(stranger.cookie()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"category":"BUG","subject":"x","body":"y","workspaceId":"%s"}""".formatted(customer.workspaceId())))
                .andExpect(status().isBadRequest());
        String id = JsonPath.read(mvc.perform(post("/api/v1/support/tickets").cookie(customer.cookie()).with(csrf())
                .contentType(MediaType.APPLICATION_JSON).content("""
                        {"category":"ABUSE","subject":"Spam","body":"Someone calls us every day","workspaceId":"%s"}"""
                        .formatted(customer.workspaceId())))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.id");

        mvc.perform(get("/api/v1/platform/tickets").param("category", "ABUSE").param("status", "OPEN").cookie(op.cookie()))
                .andExpect(jsonPath("$.items[?(@.id == '%s')].workspaceName".formatted(id)).value("Platform Kft."));
        mvc.perform(put("/api/v1/platform/tickets/{id}", id).cookie(op.cookie()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"RESOLVED\",\"operatorNote\":\"Number blocked\"}"))
                .andExpect(jsonPath("$.resolvedAt").isNotEmpty());
        mvc.perform(get("/api/v1/support/tickets").cookie(customer.cookie()))
                .andExpect(jsonPath("$.items[0].status").value("RESOLVED"))
                .andExpect(jsonPath("$.items[0].operatorNote").value("Number blocked"));
        mvc.perform(get("/api/v1/support/tickets").cookie(stranger.cookie())).andExpect(jsonPath("$.total").value(0));
    }
}
