package com.joaofsdev.scheduling.shared.web;

import java.net.URI;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/**
 * Builds RFC 7807 / RFC 9457 problem documents with a consistent "type".
 *
 * <p>The type is a URN rather than an http URL: it identifies the kind of error without promising
 * a web page that documents it.
 */
public final class ProblemDetails {

    private static final String TYPE_PREFIX = "urn:slotguard:problem:";

    private ProblemDetails() {
    }

    public static ProblemDetail of(HttpStatus status, String code, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setType(URI.create(TYPE_PREFIX + code));
        problem.setTitle(title);
        return problem;
    }
}
