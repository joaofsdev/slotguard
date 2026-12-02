package com.joaofsdev.scheduling.provider.domain;

import com.joaofsdev.scheduling.shared.error.BusinessRuleException;
import java.time.ZoneId;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * A professional who sells time slots. The id is the same as the user account id. The e-mail
 * belongs to the account (auth module), not to this profile.
 *
 * @param timeZone the provider's own zone: availability windows are interpreted in it
 * @param slug     public identifier used in URLs, e.g. /providers/ana-personal/slots
 */
public record Provider(UUID id, String name, ZoneId timeZone, String slug) {

    private static final Pattern SLUG = Pattern.compile("^[a-z0-9]+(-[a-z0-9]+)*$");

    /** "me" would collide with the /providers/me/** routes. */
    private static final String RESERVED_SLUG = "me";

    public Provider {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(timeZone, "timeZone");
        if (name == null || name.isBlank() || name.length() > 120) {
            throw new BusinessRuleException("invalid-provider-name", "Name must have between 1 and 120 characters");
        }
        if (slug == null || slug.length() > 80 || !SLUG.matcher(slug).matches() || slug.equals(RESERVED_SLUG)) {
            throw new BusinessRuleException("invalid-slug",
                    "Slug must be lowercase letters, digits and single hyphens, and cannot be 'me'");
        }
    }
}
