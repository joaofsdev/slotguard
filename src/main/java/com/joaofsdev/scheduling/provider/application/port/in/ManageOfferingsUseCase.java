package com.joaofsdev.scheduling.provider.application.port.in;

import com.joaofsdev.scheduling.provider.domain.Offering;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/** What a provider can do with their own offerings. */
public interface ManageOfferingsUseCase {

    List<Offering> listActive(UUID providerId);

    Offering get(UUID providerId, UUID offeringId);

    Offering create(CreateOfferingCommand command);

    Offering update(UpdateOfferingCommand command);

    void archive(UUID providerId, UUID offeringId);

    record CreateOfferingCommand(UUID providerId, String name, int durationMinutes, BigDecimal price) {
    }

    record UpdateOfferingCommand(UUID providerId, UUID offeringId, String name, int durationMinutes,
                                 BigDecimal price) {
    }
}
