package com.joaofsdev.scheduling.booking.domain;

import com.joaofsdev.scheduling.shared.error.ConflictException;
import java.time.Instant;

/**
 * Another confirmed booking of the same provider overlaps the requested time. Raised when the
 * database's booking_no_overlap exclusion constraint rejects the insert (SQLState 23P01). 409.
 */
public class SlotAlreadyTakenException extends ConflictException {

    public SlotAlreadyTakenException(Instant start, Instant end) {
        super("slot-already-taken", "The time %s - %s is no longer available".formatted(start, end));
    }
}
