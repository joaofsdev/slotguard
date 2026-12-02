package com.joaofsdev.scheduling.provider.domain;

import com.joaofsdev.scheduling.shared.error.BusinessRuleException;
import java.time.DayOfWeek;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * All the weekly working windows of one provider. Always replaced as a whole (PUT), so the
 * invariant "no two windows overlap" is checked over the complete set at once.
 *
 * <p>The database enforces the same rule with an exclusion constraint; checking it here gives
 * the client a clear 422 instead of a generic constraint error.
 */
public record WeeklyAvailability(UUID providerId, List<AvailabilityWindow> windows) {

    private static final Comparator<AvailabilityWindow> CHRONOLOGICAL =
            Comparator.comparing(AvailabilityWindow::dayOfWeek).thenComparing(AvailabilityWindow::start);

    public WeeklyAvailability {
        Objects.requireNonNull(providerId, "providerId");
        windows = windows.stream().sorted(CHRONOLOGICAL).toList();
        // After sorting, an overlap can only happen between neighbours.
        for (int i = 1; i < windows.size(); i++) {
            AvailabilityWindow previous = windows.get(i - 1);
            AvailabilityWindow current = windows.get(i);
            if (previous.overlaps(current)) {
                throw new BusinessRuleException("overlapping-availability",
                        "Windows %s %s-%s and %s-%s overlap".formatted(
                                current.dayOfWeek(), previous.start(), previous.end(), current.start(), current.end()));
            }
        }
    }

    public List<AvailabilityWindow> windowsOn(DayOfWeek day) {
        return windows.stream().filter(window -> window.dayOfWeek() == day).toList();
    }
}
