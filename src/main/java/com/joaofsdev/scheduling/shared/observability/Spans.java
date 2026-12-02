package com.joaofsdev.scheduling.shared.observability;

import com.joaofsdev.scheduling.shared.error.DomainException;
import com.joaofsdev.scheduling.shared.error.TemporarilyUnavailableException;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.api.trace.StatusCode;

/** Conventions shared by the manual spans. Attributes carry ids only, never personal data. */
public final class Spans {

    /** The ProblemDetail code of a business outcome, e.g. "slot-already-taken". */
    public static final AttributeKey<String> PROBLEM = AttributeKey.stringKey("slotguard.problem");

    private Spans() {
    }

    /**
     * A slot that is already taken (409) or a request that breaks a rule (422) is a normal answer,
     * not a failure of the system: recorded as an attribute, so it can be searched, with the span
     * status left alone. Anything else, including a lock timeout (503), marks the span as an error.
     */
    public static void recordFailure(Span span, RuntimeException ex) {
        if (ex instanceof DomainException domain && !(ex instanceof TemporarilyUnavailableException)) {
            span.setAttribute(PROBLEM, domain.code());
            return;
        }
        span.recordException(ex);
        span.setStatus(StatusCode.ERROR, ex.getClass().getSimpleName());
    }
}
