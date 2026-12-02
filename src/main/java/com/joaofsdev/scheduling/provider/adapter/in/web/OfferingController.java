package com.joaofsdev.scheduling.provider.adapter.in.web;

import com.joaofsdev.scheduling.provider.application.port.in.ManageOfferingsUseCase;
import com.joaofsdev.scheduling.provider.application.port.in.ManageOfferingsUseCase.CreateOfferingCommand;
import com.joaofsdev.scheduling.provider.application.port.in.ManageOfferingsUseCase.UpdateOfferingCommand;
import com.joaofsdev.scheduling.provider.domain.Offering;
import com.joaofsdev.scheduling.shared.security.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The authenticated provider's own offerings. The provider id always comes from the token,
 * never from the URL or body, so a provider cannot act on someone else's data by changing an id.
 * The PROVIDER role is required by SecurityConfig for every /providers/me/** route.
 */
@RestController
@RequestMapping("/api/v1/providers/me/offerings")
@Tag(name = "Provider offerings")
class OfferingController {

    private final ManageOfferingsUseCase offerings;

    OfferingController(ManageOfferingsUseCase offerings) {
        this.offerings = offerings;
    }

    @GetMapping
    @Operation(summary = "List my active offerings")
    List<OfferingResponse> list(@AuthenticationPrincipal Jwt jwt) {
        return offerings.listActive(CurrentUser.id(jwt)).stream().map(OfferingResponse::from).toList();
    }

    @GetMapping("/{offeringId}")
    @Operation(summary = "Get one of my offerings")
    OfferingResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID offeringId) {
        return OfferingResponse.from(offerings.get(CurrentUser.id(jwt), offeringId));
    }

    @PostMapping
    @Operation(summary = "Create an offering")
    ResponseEntity<OfferingResponse> create(@AuthenticationPrincipal Jwt jwt,
                                            @Valid @RequestBody OfferingRequest request) {
        Offering created = offerings.create(new CreateOfferingCommand(
                CurrentUser.id(jwt), request.name(), request.durationMinutes(), request.price()));
        URI location = URI.create("/api/v1/providers/me/offerings/" + created.id());
        return ResponseEntity.created(location).body(OfferingResponse.from(created));
    }

    @PutMapping("/{offeringId}")
    @Operation(summary = "Change an offering")
    OfferingResponse update(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID offeringId,
                            @Valid @RequestBody OfferingRequest request) {
        return OfferingResponse.from(offerings.update(new UpdateOfferingCommand(
                CurrentUser.id(jwt), offeringId, request.name(), request.durationMinutes(), request.price())));
    }

    @DeleteMapping("/{offeringId}")
    @Operation(summary = "Archive an offering", description = "Soft delete: existing bookings keep their offering.")
    ResponseEntity<Void> archive(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID offeringId) {
        offerings.archive(CurrentUser.id(jwt), offeringId);
        return ResponseEntity.noContent().build();
    }
}
