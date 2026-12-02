package com.joaofsdev.scheduling.provider.adapter.out.persistence;

import com.joaofsdev.scheduling.provider.domain.Offering;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * JPA mapping of the offering table.
 *
 * <p>The provider is referenced by id, not with @ManyToOne: aggregates point to each other by
 * identity, which keeps loading explicit and avoids lazy-loading surprises.
 */
@Entity
@Table(name = "offering")
class OfferingJpaEntity {

    @Id
    private UUID id;

    @Column(name = "provider_id", nullable = false)
    private UUID providerId;

    @Column(nullable = false, length = 120)
    private String name;

    @Column(name = "duration_minutes", nullable = false)
    private int durationMinutes;

    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal price;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    protected OfferingJpaEntity() {
        // required by JPA
    }

    static OfferingJpaEntity fromDomain(Offering offering) {
        OfferingJpaEntity entity = new OfferingJpaEntity();
        entity.id = offering.id();
        entity.providerId = offering.providerId();
        entity.name = offering.name();
        entity.durationMinutes = offering.durationMinutes();
        entity.price = offering.price();
        entity.archivedAt = offering.archivedAt();
        entity.createdAt = offering.createdAt();
        return entity;
    }

    Offering toDomain() {
        return Offering.restore(id, providerId, name, durationMinutes, price, archivedAt, createdAt);
    }
}
