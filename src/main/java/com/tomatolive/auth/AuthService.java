package com.tomatolive.auth;

import com.tomatolive.common.ApiException;
import com.tomatolive.common.Hashes;
import com.tomatolive.common.Role;
import com.tomatolive.config.AppProperties;
import com.tomatolive.config.JwtService;
import com.tomatolive.rider.RiderProfile;
import com.tomatolive.rider.RiderRepository;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.HexFormat;
import java.util.UUID;

@Service
public class AuthService {

    private final UserRepository users;
    private final RefreshSessionRepository sessions;
    private final PasswordEncoder passwords;
    private final JwtService jwt;
    private final AppProperties properties;
    private final RiderRepository riders;
    private final SecureRandom random = new SecureRandom();

    public AuthService(UserRepository users, RefreshSessionRepository sessions, PasswordEncoder passwords,
                       JwtService jwt, AppProperties properties, RiderRepository riders) {
        this.riders = riders;
        this.users = users;
        this.sessions = sessions;
        this.passwords = passwords;
        this.jwt = jwt;
        this.properties = properties;
    }

    @Transactional
    public AuthDtos.TokenResponse register(AuthDtos.RegisterRequest request) {
        if (request.role() == Role.ADMIN) {
            throw new ApiException(HttpStatus.FORBIDDEN, "Admin accounts cannot be registered through the public API");
        }
        if (users.findByEmailIgnoreCase(request.email()).isPresent()) {
            throw new ApiException(HttpStatus.CONFLICT, "An account with this email already exists");
        }
        UserAccount account = new UserAccount();
        account.setId(UUID.randomUUID());
        account.setEmail(request.email().trim().toLowerCase());
        account.setName(request.name().trim());
        account.setPasswordHash(passwords.encode(request.password()));
        account.setRole(request.role());
        account.setCreatedAt(Instant.now());
        users.save(account);
        if (account.getRole() == Role.RIDER) {
            RiderProfile rider = new RiderProfile();
            rider.setId(account.getId());
            rider.setUserId(account.getId());
            rider.setCapacity(2);
            rider.setAvailable(true);
            riders.save(rider);
        }
        return issue(account, false);
    }

    @Transactional
    public AuthDtos.TokenResponse login(AuthDtos.LoginRequest request) {
        UserAccount account = users.findByEmailIgnoreCase(request.email().trim())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Invalid email or password"));
        if (!account.isEnabled() || account.getPasswordHash() == null
                || !passwords.matches(request.password(), account.getPasswordHash())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Invalid email or password");
        }
        return issue(account, account.getEvalBatchId() != null);
    }

    @Transactional
    public AuthDtos.TokenResponse refresh(String refreshToken) {
        RefreshSession session = sessions.findByTokenHash(Hashes.sha256(refreshToken))
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Refresh token is invalid"));
        if (session.isRevoked() || session.getExpiresAt().isBefore(Instant.now())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Refresh token is expired");
        }
        session.setRevoked(true);
        UserAccount account = users.findById(session.getUserId())
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Account no longer exists"));
        if (!account.isEnabled()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Account is disabled");
        }
        return issue(account, account.getEvalBatchId() != null);
    }

    @Transactional
    public void logout(String refreshToken) {
        sessions.findByTokenHash(Hashes.sha256(refreshToken)).ifPresent(session -> session.setRevoked(true));
    }

    @Transactional
    public AuthDtos.TokenResponse issue(UserAccount account, boolean evaluationSession) {
        String refresh = randomToken();
        RefreshSession session = new RefreshSession();
        session.setId(UUID.randomUUID());
        session.setUserId(account.getId());
        session.setTokenHash(Hashes.sha256(refresh));
        Instant expiry = evaluationSession
                ? account.getCreatedAt().plusSeconds(properties.evalRefreshHours() * 3600L)
                : Instant.now().plusSeconds(properties.refreshDays() * 86400L);
        if (expiry.isBefore(Instant.now())) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Evaluation access has ended");
        }
        session.setExpiresAt(expiry);
        session.setCreatedAt(Instant.now());
        sessions.save(session);
        return new AuthDtos.TokenResponse(
                jwt.accessToken(account.getId(), account.getRole()),
                refresh,
                properties.accessMinutes() * 60,
                account.getRole(),
                account.getId());
    }

    @Transactional
    public AuthDtos.ProfileResponse updateProfile(UUID userId, AuthDtos.ProfilePatch patch) {
        UserAccount account = users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Account not found"));
        account.setName(patch.name().trim());
        if (patch.phone() != null) {
            account.setPhone(patch.phone().isBlank() ? null : patch.phone().trim());
        }
        return profile(account);
    }

    public AuthDtos.ProfileResponse profile(UserAccount account) {
        return new AuthDtos.ProfileResponse(account.getId(), account.getEmail(), account.getName(),
                account.getRole(), account.getPhone());
    }

    private String randomToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return HexFormat.of().formatHex(bytes);
    }
}
