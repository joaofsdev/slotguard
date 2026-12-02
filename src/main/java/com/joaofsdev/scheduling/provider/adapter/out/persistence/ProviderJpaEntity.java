package com.joaofsdev.scheduling.provider.adapter.out.persistence;

import com.joaofsdev.scheduling.provider.domain.Provider;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.ZoneId;
import java.util.UUID;

/**
 * JPA mapping of the provider table. Package-private: it never leaves this adapter, the rest of
 * the application only sees the domain {@link Provider}.
 */
@Entity
@Table(name = "provider")
class ProviderJpaEntity {

    @Id
    private UUID id;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "time_zone", nullable = false, length = 64)
    private String timeZone;

    @Column(nullable = false, length = 80)
    private String slug;

    protected ProviderJpaEntity() {
        // required by JPA
    }

    static ProviderJpaEntity fromDomain(Provider provider) {
        ProviderJpaEntity entity = new ProviderJpaEntity();
        entity.id = provider.id();
        entity.name = provider.name();
        entity.timeZone = provider.timeZone().getId();
        entity.slug = provider.slug();
        return entity;
    }

    Provider toDomain() {
        return new Provider(id, name, ZoneId.of(timeZone), slug);
    }
}
