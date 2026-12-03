package com.callforge.identity;

import com.callforge.shared.AuditEvent;
import com.callforge.shared.ConflictException;
import com.callforge.shared.NotFoundException;
import org.jspecify.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Public API of the identity module. */
@Service
@Transactional(readOnly = true)
public class UserAccounts {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final FindByIndexNameSessionRepository<? extends Session> sessions;
    private final ApplicationEventPublisher events;

    UserAccounts(UserRepository users, PasswordEncoder passwordEncoder,
                 FindByIndexNameSessionRepository<? extends Session> sessions, ApplicationEventPublisher events) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.sessions = sessions;
        this.events = events;
    }

    public boolean isDisabled(UUID id) {
        return users.findById(id).map(User::isDisabled).orElse(false);
    }

    /**
     * Platform administration: disables an account (signing out all of its sessions) or, with a
     * null reason, enables it again.
     */
    @Transactional
    public void setDisabled(UUID id, @Nullable String reason, UUID operatorId) {
        User user = users.findById(id).orElseThrow(() -> new NotFoundException("User", id));
        if (reason == null) {
            if (!user.isDisabled()) return;
            user.enable();
            events.publishEvent(new AuditEvent(null, operatorId, "platform.user_enabled", "user", id, Map.of()));
            return;
        }
        user.disable(reason);
        int ended = 0;
        for (String sessionId : sessions.findByPrincipalName(user.getEmail()).keySet()) {
            sessions.deleteById(sessionId);
            ended++;
        }
        events.publishEvent(new AuditEvent(null, operatorId, "platform.user_disabled", "user", id,
                Map.of("reason", reason, "sessionsEnded", ended)));
    }

    @Transactional
    public UserSummary register(String email, String rawPassword, String fullName, String locale) {
        if (users.findByEmail(email).isPresent()) {
            throw new ConflictException("An account with this e-mail address already exists");
        }
        User user = new User(email, passwordEncoder.encode(rawPassword), fullName, normalizeLocale(locale));
        return users.save(user).toSummary();
    }

    public Optional<UserSummary> findById(UUID id) {
        return users.findById(id).map(User::toSummary);
    }

    public Optional<UserSummary> findByEmail(String email) {
        return users.findByEmail(email).map(User::toSummary);
    }

    public Map<UUID, UserSummary> findAll(Collection<UUID> ids) {
        if (ids.isEmpty()) return Map.of();
        List<User> found = users.findByIdIn(ids);
        return found.stream().map(User::toSummary).collect(Collectors.toMap(UserSummary::id, Function.identity()));
    }

    @Transactional
    public UserSummary updateProfile(UUID id, String fullName, String locale) {
        User user = users.findById(id).orElseThrow();
        user.updateProfile(fullName, normalizeLocale(locale));
        return user.toSummary();
    }

    /** Changes the password after checking the current one. */
    @Transactional
    public void changePassword(UUID id, String currentPassword, String newPassword) {
        User user = users.findById(id).orElseThrow();
        if (!passwordEncoder.matches(currentPassword, user.getPasswordHash())) {
            throw new com.callforge.shared.BadRequestException("The current password is not correct");
        }
        user.changePassword(passwordEncoder.encode(newPassword));
    }

    static String normalizeLocale(String locale) {
        return "en".equalsIgnoreCase(locale) ? "en" : "hu";
    }
}
