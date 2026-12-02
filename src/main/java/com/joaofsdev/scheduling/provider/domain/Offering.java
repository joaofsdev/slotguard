package com.joaofsdev.scheduling.provider.domain;

import com.joaofsdev.scheduling.shared.error.BusinessRuleException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * A service a provider sells: a name, how long it takes and its price.
 *
 * <p>Invariants are checked here, not only in the request DTO, so no code path can create an
 * invalid offering. Price uses BigDecimal with a fixed scale of 2: never double for money.
 */
public final class Offering {

    static final int MAX_DURATION_MINUTES = 720;
    /**
     * Durations are whole multiples of the booking grid (slotguard.booking.slot-step, 15 min), so
     * back-to-back bookings fill a window exactly: a 50-minute session would leave a 10-minute hole
     * before the next 15-minute start that nobody could book.
     */
    static final int DURATION_STEP_MINUTES = 15;
    static final int MAX_NAME_LENGTH = 120;
    static final int PRICE_SCALE = 2;

    private final UUID id;
    private final UUID providerId;
    private String name;
    private int durationMinutes;
    private BigDecimal price;
    private Instant archivedAt;
    private final Instant createdAt;

    private Offering(UUID id, UUID providerId, String name, int durationMinutes, BigDecimal price,
                     Instant archivedAt, Instant createdAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.providerId = Objects.requireNonNull(providerId, "providerId");
        this.createdAt = Objects.requireNonNull(createdAt, "createdAt");
        this.archivedAt = archivedAt;
        changeDetails(name, durationMinutes, price);
    }

    /** Creates a new, active offering. */
    public static Offering create(UUID providerId, String name, int durationMinutes, BigDecimal price, Instant now) {
        return new Offering(UUID.randomUUID(), providerId, name, durationMinutes, price, null, now);
    }

    /** Rebuilds an offering that already exists (used by the persistence adapter). */
    public static Offering restore(UUID id, UUID providerId, String name, int durationMinutes, BigDecimal price,
                                   Instant archivedAt, Instant createdAt) {
        return new Offering(id, providerId, name, durationMinutes, price, archivedAt, createdAt);
    }

    public void changeDetails(String name, int durationMinutes, BigDecimal price) {
        if (name == null || name.isBlank() || name.length() > MAX_NAME_LENGTH) {
            throw new BusinessRuleException("invalid-offering-name",
                    "Name must have between 1 and " + MAX_NAME_LENGTH + " characters");
        }
        if (durationMinutes <= 0 || durationMinutes > MAX_DURATION_MINUTES
                || durationMinutes % DURATION_STEP_MINUTES != 0) {
            throw new BusinessRuleException("invalid-offering-duration",
                    "Duration must be a multiple of %d minutes, between %d and %d"
                            .formatted(DURATION_STEP_MINUTES, DURATION_STEP_MINUTES, MAX_DURATION_MINUTES));
        }
        if (price == null || price.signum() < 0 || price.scale() > PRICE_SCALE) {
            throw new BusinessRuleException("invalid-offering-price",
                    "Price must be zero or positive, with at most " + PRICE_SCALE + " decimal places");
        }
        this.name = name.strip();
        this.durationMinutes = durationMinutes;
        // 50 and 50.0 become 50.00: one representation per amount. Safe because scale <= 2 was checked.
        this.price = price.setScale(PRICE_SCALE, RoundingMode.UNNECESSARY);
    }

    /** Soft delete: past bookings keep pointing to this offering. Archiving twice keeps the first date. */
    public void archive(Instant now) {
        if (archivedAt == null) {
            archivedAt = now;
        }
    }

    public boolean isActive() {
        return archivedAt == null;
    }

    public boolean belongsTo(UUID providerId) {
        return this.providerId.equals(providerId);
    }

    public Duration duration() {
        return Duration.ofMinutes(durationMinutes);
    }

    public UUID id() {
        return id;
    }

    public UUID providerId() {
        return providerId;
    }

    public String name() {
        return name;
    }

    public int durationMinutes() {
        return durationMinutes;
    }

    public BigDecimal price() {
        return price;
    }

    public Instant archivedAt() {
        return archivedAt;
    }

    public Instant createdAt() {
        return createdAt;
    }
}
