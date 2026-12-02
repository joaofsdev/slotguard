package com.joaofsdev.scheduling.auth.application.port.in;

import java.util.Optional;
import java.util.UUID;

/**
 * How other modules reach a user. The e-mail lives only in the auth module; events carry the user
 * id, and the module that sends a message asks for the address at the moment it sends.
 */
public interface UserContactQuery {

    Optional<String> emailOf(UUID userId);
}
