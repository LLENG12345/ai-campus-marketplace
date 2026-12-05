package com.example.marketplace_backend;

import com.example.marketplace_backend.admin.*;
import com.example.marketplace_backend.auth.AuthRequests;
import com.example.marketplace_backend.config.AdminBootstrap;
import com.example.marketplace_backend.user.*;
import jakarta.validation.Validator;
import java.util.Map;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.*;
import tools.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties="test.database.expected=round1_test")
@org.springframework.test.context.ContextConfiguration(initializers=IsolatedDatabaseInitializer.class)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Round1IntegrationTests {
    private static final String PASSWORD = "OnlyForTests42!";
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoSpyBean UserRepository users;
    @MockitoSpyBean AdminOperationLogRepository logs;
    @Autowired PasswordEncoder passwords;
    @Autowired Validator validator;
    @Autowired DataSource dataSource;
    private Long userId;
    private Long adminId;

    @BeforeEach
    void setUp() throws Exception {
        try (var connection = dataSource.getConnection()) {
            assertEquals("round1_test", connection.getCatalog().toLowerCase(), "Never clean a development database");
        }
        reset(logs, users);
        logs.deleteAll();
        users.deleteAll();
        userId = users.saveAndFlush(new User("student", "student@example.test", passwords.encode(PASSWORD),
                "同学", User.Role.USER)).getId();
        adminId = users.saveAndFlush(new User("campus_admin", "admin@example.test", passwords.encode(PASSWORD),
                "管理员", User.Role.ADMIN)).getId();
    }

    private ResultActions postJson(String path, Object body) throws Exception {
        return mvc.perform(post(path).with(csrf()).contentType("application/json").content(json.writeValueAsString(body)));
    }

    private MockHttpSession login(String username) throws Exception {
        return (MockHttpSession) postJson("/api/auth/login", Map.of("username", username, "password", PASSWORD))
                .andExpect(status().isOk()).andReturn().getRequest().getSession(false);
    }

    private ResultActions statusChange(MockHttpSession session, Long id, boolean enabled, String reason) throws Exception {
        return mvc.perform(patch("/api/admin/users/{id}/status", id).session(session).with(csrf())
                .contentType("application/json")
                .content(json.writeValueAsString(Map.of("enabled", enabled, "reason", reason))));
    }

    @Test
    void registerHashesPasswordAndRejectsDuplicateAccounts() throws Exception {
        var request = new AuthRequests.Register("new_student", "new@example.test", PASSWORD, "新同学");
        var response = postJson("/api/auth/register", request).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.role").value("USER")).andReturn().getResponse().getContentAsString();
        assertFalse(response.contains("password"));
        User saved = users.findByUsernameIgnoreCase("new_student").orElseThrow();
        assertNotEquals(PASSWORD, saved.getPasswordHash());
        assertTrue(passwords.matches(PASSWORD, saved.getPasswordHash()));
        postJson("/api/auth/register", request).andExpect(status().isConflict());
        postJson("/api/auth/register", new AuthRequests.Register("other_student", "NEW@example.test", PASSWORD, "重复邮箱"))
                .andExpect(status().isConflict());
        postJson("/api/auth/register", new AuthRequests.Register("NEW_STUDENT", "other@example.test", PASSWORD, "重复名字"))
                .andExpect(status().isConflict());
    }

    @Test
    void validatesRequestsAndRejectsRoleInjection() throws Exception {
        postJson("/api/auth/register", Map.of("username", "x", "email", "bad", "password", "short", "nickname", ""))
                .andExpect(status().isBadRequest());
        postJson("/api/auth/register", Map.of("username", "hacker", "email", "hack@example.test", "password", PASSWORD,
                "nickname", "越权", "role", "ADMIN")).andExpect(status().isBadRequest());
        assertTrue(users.findByUsernameIgnoreCase("hacker").isEmpty());
    }

    @Test
    void loginRestoresIdentityAndRejectsWrongOrDisabledCredentials() throws Exception {
        var session = login("STUDENT");
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(userId)).andExpect(jsonPath("$.data.passwordHash").doesNotExist());
        postJson("/api/auth/login", Map.of("username", "student", "password", "WrongPassword"))
                .andExpect(status().isUnauthorized());
        postJson("/api/auth/login", Map.of("username", "absent", "password", "WrongPassword"))
                .andExpect(status().isUnauthorized());
        statusChange(login("campus_admin"), userId, false, "验收禁用").andExpect(status().isOk());
        postJson("/api/auth/login", Map.of("username", "student", "password", PASSWORD)).andExpect(status().isUnauthorized());
    }

    @Test
    void csrfAndSessionFixationProtectionUseRealTokens() throws Exception {
        mvc.perform(post("/api/auth/login").contentType("application/json").content("{}"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value(403));
        var tokenResponse = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        var session = (MockHttpSession) tokenResponse.getRequest().getSession(false);
        String previousId = session.getId();
        var token = json.readTree(tokenResponse.getResponse().getContentAsString()).get("data");
        mvc.perform(post("/api/auth/login").session(session)
                        .with(request -> { request.setRequestedSessionId(previousId); request.setRequestedSessionIdValid(true); return request; })
                        .header(token.get("headerName").asText(), token.get("token").asText())
                        .contentType("application/json").content(json.writeValueAsString(Map.of("username", "student", "password", PASSWORD))))
                .andExpect(status().isOk());
        assertNotEquals(previousId, session.getId());
        mvc.perform(patch("/api/users/me").session(session)
                        .header(token.get("headerName").asText(), token.get("token").asText())
                        .contentType("application/json").content("{\"school\":\"旧令牌\"}"))
                .andExpect(status().isForbidden());
        var refreshed = mvc.perform(get("/api/auth/csrf").session(session)).andReturn();
        var newToken = json.readTree(refreshed.getResponse().getContentAsString()).get("data");
        mvc.perform(patch("/api/users/me").session(session)
                        .header(newToken.get("headerName").asText(), newToken.get("token").asText())
                        .contentType("application/json").content("{\"school\":\"新令牌\"}"))
                .andExpect(status().isOk());
    }

    @Test
    void unauthenticatedAndOrdinaryUsersCannotUseAdminApis() throws Exception {
        mvc.perform(get("/api/users/me")).andExpect(status().isUnauthorized());
        var session = login("student");
        mvc.perform(get("/api/admin/users").session(session)).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/operation-logs").session(session)).andExpect(status().isForbidden());
        statusChange(session, userId, false, "越权").andExpect(status().isForbidden());
    }

    @Test
    void logoutInvalidatesSession() throws Exception {
        var session = login("student");
        String oldId = session.getId();
        mvc.perform(post("/api/auth/logout").session(session).with(csrf())).andExpect(status().isOk());
        assertTrue(session.isInvalid());
        mvc.perform(get("/api/users/me").cookie(new jakarta.servlet.http.Cookie("JSESSIONID", oldId)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void profileUpdatesOnlyAllowedFieldsOfCurrentUser() throws Exception {
        var session = login("student");
        mvc.perform(patch("/api/users/me").session(session).with(csrf()).contentType("application/json")
                        .content("{\"nickname\":\"新昵称\",\"school\":\"校园\",\"contact\":\"私密联系方式\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.contact").value("私密联系方式"));
        mvc.perform(patch("/api/users/me").session(session).with(csrf()).contentType("application/json")
                        .content("{\"role\":\"ADMIN\",\"enabled\":true}"))
                .andExpect(status().isBadRequest());
        mvc.perform(patch("/api/users/{id}", adminId).session(session).with(csrf()).contentType("application/json")
                        .content("{\"nickname\":\"篡改\"}"))
                .andExpect(status().isNotFound());
        assertEquals("管理员", users.findById(adminId).orElseThrow().getNickname());
        assertEquals(User.Role.USER, users.findById(userId).orElseThrow().getRole());
    }

    @Test
    void disableThenRestoreNeverRevivesOldSessionsAndRecordsBothActions() throws Exception {
        var oldSession = login("student");
        var unusedSession = login("student");
        var admin = login("campus_admin");
        statusChange(admin, userId, false, "违规核查").andExpect(status().isOk());
        mvc.perform(get("/api/users/me").session(oldSession)).andExpect(status().isUnauthorized());
        assertTrue(oldSession.isInvalid());
        statusChange(admin, userId, true, "核查完成").andExpect(status().isOk());
        mvc.perform(get("/api/users/me").session(unusedSession)).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/me").session(login("student"))).andExpect(status().isOk());
        mvc.perform(get("/api/admin/operation-logs").session(admin))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.records[0].action").value("ENABLE_USER"))
                .andExpect(jsonPath("$.data.records[1].reason").value("违规核查"));
    }

    @Test
    void statusChangesRequireReasonAndProtectAdminAccounts() throws Exception {
        var admin = login("campus_admin");
        statusChange(admin, userId, false, " ").andExpect(status().isBadRequest());
        statusChange(admin, adminId, false, "不能禁用管理员").andExpect(status().isForbidden());
        statusChange(admin, userId, true, "重复恢复").andExpect(status().isConflict());
        statusChange(admin, Long.MAX_VALUE, false, "不存在").andExpect(status().isNotFound());
        assertEquals(0, logs.count());
    }

    @Test
    void passwordChangeChecksOldPasswordAndInvalidatesEverySession() throws Exception {
        var session = login("student");
        var otherDevice = login("student");
        mvc.perform(put("/api/users/me/password").session(session).with(csrf()).contentType("application/json")
                        .content(json.writeValueAsString(Map.of("oldPassword", "WrongPassword", "newPassword", "ChangedPassword42!"))))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/users/me").session(session)).andExpect(status().isOk());
        mvc.perform(put("/api/users/me/password").session(session).with(csrf()).contentType("application/json")
                        .content(json.writeValueAsString(Map.of("oldPassword", PASSWORD, "newPassword", "ChangedPassword42!"))))
                .andExpect(status().isOk());
        assertTrue(session.isInvalid());
        mvc.perform(get("/api/users/me").session(otherDevice)).andExpect(status().isUnauthorized());
        postJson("/api/auth/login", Map.of("username", "student", "password", PASSWORD)).andExpect(status().isUnauthorized());
        postJson("/api/auth/login", Map.of("username", "student", "password", "ChangedPassword42!")).andExpect(status().isOk());
    }

    @Test
    void adminSearchPaginationAndPrivacy() throws Exception {
        var admin = login("campus_admin");
        for (String keyword : new String[]{"STUDENT", "student@example", "同学"}) {
            mvc.perform(get("/api/admin/users").session(admin).param("keyword", keyword).param("size", "1"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").value(1))
                    .andExpect(jsonPath("$.data.page").value(1)).andExpect(jsonPath("$.data.size").value(1))
                    .andExpect(jsonPath("$.data.records[0].passwordHash").doesNotExist())
                    .andExpect(jsonPath("$.data.records[0].contact").doesNotExist());
        }
        mvc.perform(get("/api/admin/users").session(admin).param("keyword", "%"))
                .andExpect(jsonPath("$.data.total").value(0));
        mvc.perform(get("/api/admin/users").session(admin).param("size", "101")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/operation-logs").session(admin).param("page", "0")).andExpect(status().isBadRequest());
    }

    @Test
    void auditFailureRollsBackUserStatusAndSessionVersion() throws Exception {
        var admin = login("campus_admin");
        doThrow(new IllegalStateException("Simulated audit failure")).when(logs).save(any(AdminOperationLog.class));
        statusChange(admin, userId, false, "回滚测试").andExpect(status().isInternalServerError());
        var user = users.findById(userId).orElseThrow();
        assertTrue(user.isEnabled());
        assertEquals(0, user.getSessionVersion());
        assertEquals(0, logs.count());
    }

    @Test
    void administratorBootstrapIsExplicitAndDoesNotResetPasswordsOrPromoteUsers() {
        var args = new DefaultApplicationArguments(new String[0]);
        String hash = users.findById(adminId).orElseThrow().getPasswordHash();
        new AdminBootstrap(users, passwords, validator, "campus_admin", "ignored@example.test", "AnotherPassword42!").run(args);
        assertEquals(hash, users.findById(adminId).orElseThrow().getPasswordHash());
        assertThrows(IllegalStateException.class, () -> new AdminBootstrap(users, passwords, validator,
                "student", "ignored@example.test", PASSWORD).run(args));
        new AdminBootstrap(users, passwords, validator, "new_admin", "new_admin@example.test", PASSWORD).run(args);
        assertEquals(User.Role.ADMIN, users.findByUsernameIgnoreCase("new_admin").orElseThrow().getRole());
    }

    @Test
    void databaseFailureDuringSessionCheckReturnsSafeJson() throws Exception {
        var session = login("student");
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("Simulated database outage"))
                .when(users).findById(userId);
        mvc.perform(get("/api/users/me").session(session)).andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value(500)).andExpect(jsonPath("$.data").isEmpty())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Simulated"))));
    }
}
