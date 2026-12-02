package com.joaofsdev.scheduling.auth.adapter.out.persistence;

import com.joaofsdev.scheduling.auth.domain.Role;
import com.joaofsdev.scheduling.auth.domain.UserAccount;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "user_account")
class UserAccountJpaEntity {

    @Id
    private UUID id;

    @Column(nullable = false, length = 320)
    private String email;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    /** Stored as text ("PROVIDER"), matching the CHECK constraint; never as the enum ordinal. */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected UserAccountJpaEntity() {
        // required by JPA
    }

    static UserAccountJpaEntity fromDomain(UserAccount account) {
        UserAccountJpaEntity entity = new UserAccountJpaEntity();
        entity.id = account.id();
        entity.email = account.email();
        entity.passwordHash = account.passwordHash();
        entity.role = account.role();
        entity.createdAt = account.createdAt();
        return entity;
    }

    UserAccount toDomain() {
        return new UserAccount(id, email, passwordHash, role, createdAt);
    }
}
