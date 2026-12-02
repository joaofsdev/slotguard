package com.joaofsdev.scheduling.architecture;

import static com.tngtech.archunit.base.DescribedPredicate.not;
import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.joaofsdev.scheduling.shared.time.ClockConfig;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.FieldSource;

/**
 * Architecture rules, checked on every build. They turn the conventions in CLAUDE.md into
 * failing tests, so the structure cannot erode silently.
 */
class ArchitectureTest {

    private static final String ROOT = "com.joaofsdev.scheduling";

    /** Business modules. shared is not a module: everyone may use it, it uses no one. */
    static final List<String> MODULES = List.of("auth", "provider", "customer", "booking", "notification");

    private static JavaClasses classes;

    @BeforeAll
    static void importClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(ROOT);
    }

    @Test
    void domainDoesNotDependOnFrameworks() {
        noClasses().that().resideInAPackage("..domain..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        "org.springframework..", "jakarta.persistence..", "org.hibernate..")
                .because("the domain is plain Java: business rules must not depend on Spring or JPA")
                .check(classes);
    }

    @Test
    void domainDoesNotDependOnOuterLayers() {
        noClasses().that().resideInAPackage("..domain..")
                .should().dependOnClassesThat().resideInAnyPackage("..application..", "..adapter..")
                .because("dependencies point inwards: adapter -> application -> domain")
                .check(classes);
    }

    @ParameterizedTest
    @FieldSource("MODULES")
    void adaptersDoNotCallAdaptersOfOtherModules(String module) {
        String modulePackage = ROOT + "." + module;
        noClasses().that().resideInAPackage("..adapter..").and().resideOutsideOfPackage(modulePackage + "..")
                .should().dependOnClassesThat().resideInAPackage(modulePackage + ".adapter..")
                .because("modules talk through application ports, never adapter to adapter")
                .allowEmptyShould(true)
                .check(classes);
    }

    @ParameterizedTest
    @FieldSource("MODULES")
    void otherModulesUseOnlyInputPortsAndDomain(String module) {
        String modulePackage = ROOT + "." + module;
        noClasses().that().resideOutsideOfPackage(modulePackage + "..")
                .should().dependOnClassesThat(
                        resideInAPackage(modulePackage + ".adapter..")
                                .or(resideInAPackage(modulePackage + ".application..")
                                        .and(not(resideInAPackage(modulePackage + ".application.port.in..")))))
                .because("a module's public API is its application.port.in package (plus domain types); "
                        + "its services, output ports and adapters are internal")
                .allowEmptyShould(true)
                .check(classes);
    }

    @Test
    void sharedDoesNotDependOnModules() {
        noClasses().that().resideInAPackage(ROOT + ".shared..")
                .should().dependOnClassesThat().resideInAnyPackage(
                        MODULES.stream().map(module -> ROOT + "." + module + "..").toArray(String[]::new))
                .because("shared is infrastructure used by every module, so it cannot know any of them")
                .check(classes);
    }

    @Test
    void currentTimeComesOnlyFromTheInjectedClock() {
        noClasses().that().doNotBelongToAnyOf(ClockConfig.class)
                .should().callMethod(Instant.class, "now")
                .orShould().callMethod(LocalDate.class, "now")
                .orShould().callMethod(LocalDateTime.class, "now")
                .orShould().callMethod(LocalTime.class, "now")
                .orShould().callMethod(ZonedDateTime.class, "now")
                .orShould().callMethod(OffsetDateTime.class, "now")
                .orShould().callMethod(Clock.class, "systemUTC")
                .orShould().callMethod(Clock.class, "systemDefaultZone")
                .because("time must come from the injected Clock bean, so tests can control it")
                .check(classes);
    }
}
