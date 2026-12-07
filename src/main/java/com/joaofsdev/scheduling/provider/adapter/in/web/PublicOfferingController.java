package com.joaofsdev.scheduling.provider.adapter.in.web;

import com.joaofsdev.scheduling.provider.application.port.in.BrowseOfferingsQuery;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * What a customer can book with a provider, found by the public slug. Public in SecurityConfig,
 * like the free slots: a customer needs an offering id before asking for slots or booking.
 */
@RestController
@Tag(name = "Public catalogue")
class PublicOfferingController {

    private final BrowseOfferingsQuery catalogue;

    PublicOfferingController(BrowseOfferingsQuery catalogue) {
        this.catalogue = catalogue;
    }

    @GetMapping("/api/v1/providers/{slug}/offerings")
    @SecurityRequirements // no token needed: overrides the global bearer requirement in OpenApiConfig
    @Operation(summary = "List a provider's offerings",
            description = "Active offerings, ordered by name. Use an id with the slots endpoint and POST /bookings.")
    @ApiResponse(responseCode = "404", description = "No provider has this slug (provider-not-found)")
    List<OfferingResponse> list(@PathVariable @Parameter(example = "demo-barber") String slug) {
        return catalogue.activeOfferingsOf(slug).stream().map(OfferingResponse::from).toList();
    }
}
