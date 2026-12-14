package pl.kiedydojade;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** The hexagon: the domain knows nothing about Spring, the adapters or the infrastructure libraries. */
@AnalyzeClasses(packages = "pl.kiedydojade", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {

    @ArchTest
    static final ArchRule domainDoesNotDependOnFrameworksOrAdapters = noClasses().that().resideInAPackage("..domain..")
            .should().dependOnClassesThat().resideInAnyPackage(
                    "org.springframework..", "..adapter..", "..config..",
                    "jakarta..", "javax..", "tools.jackson..", "com.fasterxml..",
                    "java.sql..", "java.net.http..", "java.net..", "org.slf4j..", "org.postgresql..")
            .because("the domain is plain Java: models, matching, delay calculation and ports");

    @ArchTest
    static final ArchRule modelDoesNotDependOnTrackingOrPorts = noClasses().that().resideInAPackage("..domain.model..")
            .should().dependOnClassesThat().resideInAnyPackage("..domain.tracking..", "..domain.port..");

    @ArchTest
    static final ArchRule portsDoNotDependOnTracking = noClasses().that().resideInAPackage("..domain.port..")
            .should().dependOnClassesThat().resideInAPackage("..domain.tracking..");

    @ArchTest
    static final ArchRule controllersOnlyTalkToServices = noClasses()
            .that().areAnnotatedWith(org.springframework.web.bind.annotation.RestController.class)
            .should().dependOnClassesThat().resideInAnyPackage("..domain.port..", "..domain.tracking..", "..config..")
            .because("controllers are thin: they map HTTP and delegate to a *Service, which holds the logic");

    @ArchTest
    static final ArchRule servicesAreNamedServices = classes()
            .that().areAnnotatedWith(org.springframework.stereotype.Service.class)
            .should().haveSimpleNameEndingWith("Service");

    @ArchTest
    static final ArchRule adaptersDoNotDependOnEachOther = slices().matching("..adapter.(*)..")
            .should().notDependOnEachOther();
}
