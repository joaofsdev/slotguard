package com.joaofsdev.scheduling.provider.domain;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.joaofsdev.scheduling.shared.error.BusinessRuleException;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ProviderTest {

    private static final ZoneId ZONE = ZoneId.of("America/Sao_Paulo");

    @ParameterizedTest
    @ValueSource(strings = {"ana", "ana-personal", "studio-42"})
    void shouldAcceptUrlFriendlySlugs(String slug) {
        assertThatCode(() -> new Provider(UUID.randomUUID(), "Ana", ZONE, slug)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"me", "Ana", "ana--personal", "-ana", "ana personal", ""})
    void shouldRejectReservedOrMalformedSlugs(String slug) {
        assertThatThrownBy(() -> new Provider(UUID.randomUUID(), "Ana", ZONE, slug))
                .isInstanceOf(BusinessRuleException.class);
    }
}
