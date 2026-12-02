package com.joaofsdev.scheduling.provider.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.joaofsdev.scheduling.shared.error.BusinessRuleException;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class OfferingTest {

    private static final UUID PROVIDER = UUID.randomUUID();
    private static final Instant NOW = Instant.parse("2030-01-07T12:00:00Z");

    @Test
    void shouldCreateActiveOfferingWithPriceNormalizedToTwoDecimals() {
        Offering offering = Offering.create(PROVIDER, "  Pilates  ", 45, new BigDecimal("80"), NOW);

        assertThat(offering.isActive()).isTrue();
        assertThat(offering.name()).isEqualTo("Pilates");
        assertThat(offering.duration()).isEqualTo(Duration.ofMinutes(45));
        assertThat(offering.price()).isEqualTo(new BigDecimal("80.00"));
        assertThat(offering.createdAt()).isEqualTo(NOW);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -15, 735})
    void shouldRejectDurationOutsideAllowedRange(int minutes) {
        assertThatThrownBy(() -> Offering.create(PROVIDER, "Pilates", minutes, BigDecimal.TEN, NOW))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Duration");
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 10, 50, 61})
    void shouldRejectDurationThatIsNotAMultipleOf15Minutes(int minutes) {
        assertThatThrownBy(() -> Offering.create(PROVIDER, "Pilates", minutes, BigDecimal.TEN, NOW))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("multiple of 15");
    }

    @ParameterizedTest
    @ValueSource(ints = {15, 30, 90, 720})
    void shouldAcceptDurationsOnThe15MinuteGrid(int minutes) {
        assertThat(Offering.create(PROVIDER, "Pilates", minutes, BigDecimal.TEN, NOW).durationMinutes())
                .isEqualTo(minutes);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "10.001"})
    void shouldRejectNegativePriceOrMoreThanTwoDecimals(String price) {
        assertThatThrownBy(() -> Offering.create(PROVIDER, "Pilates", 60, new BigDecimal(price), NOW))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("Price");
    }

    @Test
    void shouldRejectBlankName() {
        assertThatThrownBy(() -> Offering.create(PROVIDER, " ", 60, BigDecimal.TEN, NOW))
                .isInstanceOf(BusinessRuleException.class);
    }

    @Test
    void shouldKeepFirstArchiveDateWhenArchivedTwice() {
        Offering offering = Offering.create(PROVIDER, "Pilates", 60, BigDecimal.TEN, NOW);

        offering.archive(NOW.plusSeconds(10));
        offering.archive(NOW.plusSeconds(20));

        assertThat(offering.isActive()).isFalse();
        assertThat(offering.archivedAt()).isEqualTo(NOW.plusSeconds(10));
    }

    @Test
    void shouldKnowItsOwner() {
        Offering offering = Offering.create(PROVIDER, "Pilates", 60, BigDecimal.TEN, NOW);

        assertThat(offering.belongsTo(PROVIDER)).isTrue();
        assertThat(offering.belongsTo(UUID.randomUUID())).isFalse();
    }
}
