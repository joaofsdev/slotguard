package com.joaofsdev.scheduling.shared.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.SQLException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.CannotAcquireLockException;

class LockFailuresTest {

    @ParameterizedTest
    @ValueSource(strings = {"40P01", "55P03"})
    void shouldRecognizeDeadlockAndLockTimeoutAnywhereInTheCauseChain(String sqlState) {
        var wrapped = new CannotAcquireLockException("could not execute statement",
                new RuntimeException("hibernate", new SQLException("ERROR", sqlState)));

        assertThat(LockFailures.isLockFailure(wrapped)).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"23P01", "23505", "40001", "08006"})
    void shouldNotTreatOtherErrorsAsLockFailures(String sqlState) {
        assertThat(LockFailures.isLockFailure(new RuntimeException(new SQLException("ERROR", sqlState)))).isFalse();
    }
}
