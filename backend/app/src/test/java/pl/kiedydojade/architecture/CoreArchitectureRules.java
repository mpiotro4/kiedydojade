package pl.kiedydojade.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static pl.kiedydojade.architecture.ArchitectureConstants.ADAPTER;
import static pl.kiedydojade.architecture.ArchitectureConstants.APP;
import static pl.kiedydojade.architecture.ArchitectureConstants.CORE;
import static pl.kiedydojade.architecture.ArchitectureConstants.FEIGN;
import static pl.kiedydojade.architecture.ArchitectureConstants.CORE_CONFIG;
import static pl.kiedydojade.architecture.ArchitectureConstants.INFRASTRUCTURE;
import static pl.kiedydojade.architecture.ArchitectureConstants.JPA;
import static pl.kiedydojade.architecture.ArchitectureConstants.PORT;
import static pl.kiedydojade.architecture.ArchitectureConstants.REST;
import static pl.kiedydojade.architecture.ArchitectureConstants.ROOT;
import static pl.kiedydojade.architecture.ArchitectureConstants.SERVICE;
import static pl.kiedydojade.architecture.ArchitectureConstants.SERVICE_SUFFIX;
import static pl.kiedydojade.architecture.ArchitectureConstants.SPRING;
import static pl.kiedydojade.architecture.ArchitectureConstants.TRACKING;
import static pl.kiedydojade.architecture.ArchitectureConstants.concat;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.springframework.stereotype.Service;

/** {@code core}: the hexagon around the domain model: ports, tracking, services and configuration. */
@AnalyzeClasses(packages = ROOT, importOptions = ImportOption.DoNotIncludeTests.class)
class CoreArchitectureRules {

    @ArchTest
    static final ArchRule coreDoesNotDependOnAdapters = noClasses().that().resideInAPackage(CORE)
            .should().dependOnClassesThat().resideInAnyPackage(ADAPTER, APP)
            .because("adapters depend on core, never the reverse");

    @ArchTest
    static final ArchRule coreDoesNotUseRestJpaOrFeign = noClasses().that().resideInAPackage(CORE)
            .should().dependOnClassesThat().resideInAnyPackage(concat(REST, JPA, FEIGN))
            .because("HTTP, persistence and remote clients are adapters' business");

    @ArchTest
    static final ArchRule trackingAndPortsArePlainJava = noClasses().that().resideInAPackage(CORE)
            .and().resideOutsideOfPackages(SERVICE, CORE_CONFIG)
            .should().dependOnClassesThat().resideInAnyPackage(concat(SPRING, INFRASTRUCTURE))
            .because("everything in core but the services and the settings stays plain Java: ports, tracking, forecasting");

    @ArchTest
    static final ArchRule portsDoNotDependOnTracking = noClasses().that().resideInAPackage(PORT)
            .should().dependOnClassesThat().resideInAPackage(TRACKING);

    @ArchTest
    static final ArchRule servicesAreNamedServicesAndLiveInCore = classes().that().areAnnotatedWith(Service.class)
            .should().haveSimpleNameEndingWith(SERVICE_SUFFIX).andShould().resideInAPackage(CORE)
            .because("the logic behind the controllers lives in *Service classes in core");
}
