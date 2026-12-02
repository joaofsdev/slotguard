package com.joaofsdev.scheduling.shared.error;

/** The requested resource does not exist, or is not visible to the caller. Mapped to 404. */
public class ResourceNotFoundException extends DomainException {

    public ResourceNotFoundException(String resource, Object id) {
        super(resource.toLowerCase() + "-not-found", "%s %s not found".formatted(resource, id));
    }
}
