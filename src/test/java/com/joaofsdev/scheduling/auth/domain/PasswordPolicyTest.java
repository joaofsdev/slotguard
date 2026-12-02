package com.joaofsdev.scheduling.auth.domain;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.joaofsdev.scheduling.shared.error.BusinessRuleException;
import org.junit.jupiter.api.Test;

class PasswordPolicyTest {

    @Test
    void shouldAcceptPasswordOfExactly72Bytes() {
        assertThatCode(() -> PasswordPolicy.check("a".repeat(72))).doesNotThrowAnyException();
    }

    @Test
    void shouldRejectShortPassword() {
        assertThatThrownBy(() -> PasswordPolicy.check("short"))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("at least 8");
    }

    /** 40 characters, but "é" takes 2 bytes in UTF-8: 80 bytes, which BCrypt would truncate. */
    @Test
    void shouldRejectPasswordOver72BytesEvenWhenUnder72Characters() {
        assertThatThrownBy(() -> PasswordPolicy.check("é".repeat(40)))
                .isInstanceOf(BusinessRuleException.class)
                .hasMessageContaining("72 bytes");
    }
}
