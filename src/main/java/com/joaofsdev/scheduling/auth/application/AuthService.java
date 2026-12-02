package com.joaofsdev.scheduling.auth.application;

import com.joaofsdev.scheduling.auth.application.port.in.AuthUseCase;
import com.joaofsdev.scheduling.auth.application.port.in.UserContactQuery;
import com.joaofsdev.scheduling.auth.application.port.out.AccessTokenIssuer;
import com.joaofsdev.scheduling.auth.application.port.out.AccessTokenIssuer.AccessToken;
import com.joaofsdev.scheduling.auth.application.port.out.PasswordHasher;
import com.joaofsdev.scheduling.auth.application.port.out.RefreshTokenRepository;
import com.joaofsdev.scheduling.auth.application.port.out.UserAccountRepository;
import com.joaofsdev.scheduling.auth.domain.PasswordPolicy;
import com.joaofsdev.scheduling.auth.domain.RefreshToken;
import com.joaofsdev.scheduling.auth.domain.RefreshTokenReusedException;
import com.joaofsdev.scheduling.auth.domain.UserAccount;
import com.joaofsdev.scheduling.customer.application.port.in.CreateCustomerProfileUseCase;
import com.joaofsdev.scheduling.provider.application.port.in.CreateProviderProfileUseCase;
import com.joaofsdev.scheduling.provider.application.port.in.CreateProviderProfileUseCase.CreateProviderProfileCommand;
import com.joaofsdev.scheduling.shared.error.UnauthenticatedException;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Registration, login and refresh-token rotation.
 *
 * <p>Transactions: register and login use a TransactionTemplate so the slow BCrypt work runs
 * BEFORE the transaction starts. BCrypt is deliberately slow (tens of milliseconds); doing it while
 * holding one of the few pooled database connections would cap throughput for no benefit.
 */
@Service
public class AuthService implements AuthUseCase, UserContactQuery {

    private final UserAccountRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordHasher passwordHasher;
    private final AccessTokenIssuer accessTokens;
    private final CreateProviderProfileUseCase providerProfiles;
    private final CreateCustomerProfileUseCase customerProfiles;
    private final TransactionTemplate transaction;
    private final AuthProperties properties;
    private final Clock clock;

    /**
     * Compared against when the e-mail does not exist, so an unknown e-mail costs the same BCrypt
     * time as a wrong password. Otherwise response time would reveal which e-mails are registered.
     */
    private final String hashForUnknownUsers;

    public AuthService(UserAccountRepository users, RefreshTokenRepository refreshTokens,
                       PasswordHasher passwordHasher, AccessTokenIssuer accessTokens,
                       CreateProviderProfileUseCase providerProfiles, CreateCustomerProfileUseCase customerProfiles,
                       TransactionTemplate transaction, AuthProperties properties, Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordHasher = passwordHasher;
        this.accessTokens = accessTokens;
        this.providerProfiles = providerProfiles;
        this.customerProfiles = customerProfiles;
        this.transaction = transaction;
        this.properties = properties;
        this.clock = clock;
        this.hashForUnknownUsers = passwordHasher.hash(OpaqueTokens.generate());
    }

    @Override
    public UserAccount register(RegisterCommand command) {
        PasswordPolicy.check(command.password());
        String passwordHash = passwordHasher.hash(command.password()); // outside the transaction

        return transaction.execute(status -> {
            UserAccount account = UserAccount.register(
                    command.email(), passwordHash, command.role(), clock.instant());
            users.insert(account);
            // Same transaction: a failing profile (e.g. slug taken) also rolls back the account.
            switch (account.role()) {
                case PROVIDER -> providerProfiles.create(new CreateProviderProfileCommand(
                        account.id(), command.name(), command.timeZone(), command.slug()));
                case CUSTOMER -> customerProfiles.create(account.id(), command.name());
            }
            return account;
        });
    }

    @Override
    public AuthTokens login(String email, String password) {
        Optional<UserAccount> account = users.findByEmail(UserAccount.normalizeEmail(email));
        String hash = account.map(UserAccount::passwordHash).orElse(hashForUnknownUsers);
        boolean passwordMatches = passwordHasher.matches(password, hash);

        if (account.isEmpty() || !passwordMatches) {
            // One message for both cases: the client cannot tell whether the e-mail exists.
            throw new UnauthenticatedException("invalid-credentials", "Invalid e-mail or password");
        }
        // Every login starts a new token family (one per device or session).
        return transaction.execute(status -> issueTokens(account.get(), UUID.randomUUID()));
    }

    /**
     * noRollbackFor: when reuse is detected, the family revocation must be committed even though
     * the request fails with 401. With the default rollback, the revocation would be undone and
     * the stolen token family would stay usable.
     */
    @Override
    @Transactional(noRollbackFor = RefreshTokenReusedException.class)
    public AuthTokens refresh(String rawToken) {
        RefreshToken token = refreshTokens.findByHashForUpdate(OpaqueTokens.sha256Hex(rawToken))
                .orElseThrow(AuthService::invalidRefreshToken);
        Instant now = clock.instant();

        if (token.isRevoked()) {
            refreshTokens.revokeFamily(token.familyId(), now);
            throw new RefreshTokenReusedException();
        }
        if (token.isExpired(now)) {
            throw invalidRefreshToken();
        }

        token.revoke(now);
        refreshTokens.save(token);
        UserAccount account = users.findById(token.userId()).orElseThrow(AuthService::invalidRefreshToken);
        return issueTokens(account, token.familyId());
    }

    private AuthTokens issueTokens(UserAccount account, UUID familyId) {
        AccessToken accessToken = accessTokens.issue(account);
        String rawRefreshToken = OpaqueTokens.generate();
        RefreshToken refreshToken = RefreshToken.issue(account.id(), familyId,
                OpaqueTokens.sha256Hex(rawRefreshToken), clock.instant(), properties.refreshTokenTtl());
        refreshTokens.save(refreshToken);
        return new AuthTokens(accessToken.value(), accessToken.expiresAt(), rawRefreshToken, refreshToken.expiresAt());
    }

    private static UnauthenticatedException invalidRefreshToken() {
        return new UnauthenticatedException("invalid-refresh-token", "Refresh token is invalid or expired");
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<String> emailOf(UUID userId) {
        return users.findById(userId).map(UserAccount::email);
    }
}
