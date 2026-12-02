package com.joaofsdev.scheduling.provider.application;

import com.joaofsdev.scheduling.provider.application.port.in.CreateProviderProfileUseCase;
import com.joaofsdev.scheduling.provider.application.port.out.ProviderRepository;
import com.joaofsdev.scheduling.provider.domain.Provider;
import com.joaofsdev.scheduling.shared.error.BusinessRuleException;
import java.time.DateTimeException;
import java.time.ZoneId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProviderProfileService implements CreateProviderProfileUseCase {

    private final ProviderRepository providers;

    public ProviderProfileService(ProviderRepository providers) {
        this.providers = providers;
    }

    @Override
    @Transactional
    public void create(CreateProviderProfileCommand command) {
        Provider provider = new Provider(command.id(), command.name(), parseZone(command.timeZone()), command.slug());
        // A taken slug is detected by the provider_slug_uk constraint, not by a prior SELECT.
        providers.insert(provider);
    }

    private static ZoneId parseZone(String timeZone) {
        try {
            return ZoneId.of(timeZone);
        } catch (DateTimeException | NullPointerException ex) {
            throw new BusinessRuleException("invalid-time-zone",
                    "Unknown time zone '%s': use an IANA id such as America/Sao_Paulo".formatted(timeZone));
        }
    }
}
