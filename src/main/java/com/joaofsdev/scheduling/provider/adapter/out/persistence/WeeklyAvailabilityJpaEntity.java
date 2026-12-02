package com.joaofsdev.scheduling.provider.adapter.out.persistence;

import com.joaofsdev.scheduling.provider.domain.AvailabilityWindow;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.UUID;

/** One row per availability window. day_of_week uses ISO numbering, same as DayOfWeek.getValue(). */
@Entity
@Table(name = "weekly_availability")
class WeeklyAvailabilityJpaEntity {

    @Id
    private UUID id;

    @Column(name = "provider_id", nullable = false)
    private UUID providerId;

    @Column(name = "day_of_week", nullable = false)
    private short dayOfWeek;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    protected WeeklyAvailabilityJpaEntity() {
        // required by JPA
    }

    static WeeklyAvailabilityJpaEntity fromDomain(UUID providerId, AvailabilityWindow window) {
        WeeklyAvailabilityJpaEntity entity = new WeeklyAvailabilityJpaEntity();
        // Windows have no identity in the domain (they are values); the row id is a storage detail.
        entity.id = UUID.randomUUID();
        entity.providerId = providerId;
        entity.dayOfWeek = (short) window.dayOfWeek().getValue();
        entity.startTime = window.start();
        entity.endTime = window.end();
        return entity;
    }

    AvailabilityWindow toDomain() {
        return new AvailabilityWindow(DayOfWeek.of(dayOfWeek), startTime, endTime);
    }
}
