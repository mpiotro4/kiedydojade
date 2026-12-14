package pl.kiedydojade.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;
import static pl.kiedydojade.architecture.ArchitectureConstants.ADAPTER;
import static pl.kiedydojade.architecture.ArchitectureConstants.APP;
import static pl.kiedydojade.architecture.ArchitectureConstants.PORT;
import static pl.kiedydojade.architecture.ArchitectureConstants.ROOT;
import static pl.kiedydojade.architecture.ArchitectureConstants.TRACKING;

import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchRule;
import org.springframework.web.bind.annotation.RestController;

/** The adapters: independent of each other; controllers stay thin. */
@AnalyzeClasses(packages = ROOT, importOptions = ImportOption.DoNotIncludeTests.class)
class AdapterArchitectureRules {

    @ArchTest
    static final ArchRule adaptersDoNotDependOnEachOther = slices().matching("..adapter.(*)..")
            .should().notDependOnEachOther();

    @ArchTest
    static final ArchRule adaptersDoNotDependOnTheApp = noClasses().that().resideInAPackage(ADAPTER)
            .should().dependOnClassesThat().resideInAPackage(APP)
            .because("the app wires the adapters, not the other way round");

    @ArchTest
    static final ArchRule controllersOnlyTalkToServices = noClasses().that().areAnnotatedWith(RestController.class)
            .should().dependOnClassesThat().resideInAnyPackage(PORT, TRACKING, APP)
            .because("controllers are thin: they map HTTP and delegate to a *Service, which holds the logic");
}
