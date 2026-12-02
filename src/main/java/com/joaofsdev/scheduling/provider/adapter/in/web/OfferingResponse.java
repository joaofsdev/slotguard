package com.joaofsdev.scheduling.provider.adapter.in.web;

import com.joaofsdev.scheduling.provider.domain.Offering;
import java.math.BigDecimal;
import java.util.UUID;

record OfferingResponse(UUID id, String name, int durationMinutes, BigDecimal price) {

    static OfferingResponse from(Offering offering) {
        return new OfferingResponse(offering.id(), offering.name(), offering.durationMinutes(), offering.price());
    }
}
