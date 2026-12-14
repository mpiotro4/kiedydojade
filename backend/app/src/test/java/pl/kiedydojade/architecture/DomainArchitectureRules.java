package pl.kiedydojade.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static pl.kiedydojade.architecture.ArchitectureConstants.ADAPTER;
import static pl.kiedydojade.architecture.ArchitectureConstants.APP;
import static pl.kiedydojade.architecture.ArchitectureConstants.CORE;
import static pl.kiedydojade.architecture.ArchitectureConstants.DOMAIN;
import static pl.kiedydojade.architecture.ArchitectureConstants.DOMAIN_ENUMS;
import static pl.kiedydojade.architecture.ArchitectureConstants.DOMAIN_SUFFIX;
import static pl.kiedydojade.architecture.ArchitectureConstants.INFRASTRUCTURE;
import static pl.kiedydojade.architecture.ArchitectureConstants.JPA;
import static pl.kiedydojade.architecture.ArchitectureConstants.REST;
import static pl.kiedydojade.architecture.ArchitectureConstants.ROOT;
import static pl.kiedydojade.architecture.ArchitectureConstants.SPRING;
import static pl.kiedydojade.architecture.ArchitectureConstants.concat;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;

/** {@code domain}: only the pure domain model, plain Java that knows nothing else. */
@AnalyzeClasses(packages = ROOT, importOptions = ImportOption.DoNotIncludeTests.class)
class DomainArchitectureRules {

    @ArchTest
    static final ArchRule domainDoesNotDependOnCore = noClasses().that().resideInAPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAPackage(CORE)
            .because("the domain model is the centre: ports, tracking and services depend on it, never the reverse");

    @ArchTest
    static final ArchRule domainDoesNotDependOnAdapters = noClasses().that().resideInAPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAnyPackage(ADAPTER, APP);

    @ArchTest
    static final ArchRule domainIsPlainJava = noClasses().that().resideInAPackage(DOMAIN)
            .should().dependOnClassesThat().resideInAnyPackage(concat(SPRING, REST, JPA, INFRASTRUCTURE))
            .because("the domain model is plain Java: no Spring, REST, JPA or infrastructure libraries");

    @ArchTest
    static final ArchRule domainEnumsLiveInEnums = classes().that().areEnums().and().resideInAPackage(DOMAIN)
            .should().resideInAPackage(DOMAIN_ENUMS)
            .because("the domain's enums are kept together in domain.enums");

    @ArchTest
    static final ArchRule domainClassesLiveInDomain = classes().that().haveSimpleNameEndingWith(DOMAIN_SUFFIX)
            .should().resideInAPackage(DOMAIN)
            .allowEmptyShould(true);
}
