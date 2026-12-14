package pl.kiedydojade.architecture;

/** Package patterns and names shared by the architecture rules. */
final class ArchitectureConstants {
    private ArchitectureConstants() {}

    static final String ROOT = "pl.kiedydojade";

    /** The pure domain model. */
    static final String DOMAIN = "pl.kiedydojade.domain..";
    /** Every enum of the domain. */
    static final String DOMAIN_ENUMS = "pl.kiedydojade.domain.enums..";
    /** Ports, tracking, services and configuration around the domain model. */
    static final String CORE = "pl.kiedydojade.core..";
    /** Each feature of core ({@code bus}, {@code parking}, {@code timetable}, ...) has its own ports and services. */
    static final String PORT = "pl.kiedydojade.core..port..";
    static final String SERVICE = "pl.kiedydojade.core..service..";
    static final String TRACKING = "pl.kiedydojade.core..tracking..";
    static final String CORE_CONFIG = "pl.kiedydojade.core.config..";

    static final String ADAPTER = "pl.kiedydojade.adapter..";
    /** The runnable app: main class and wiring ({@code app.config}, not {@code core.config}). */
    static final String APP = "pl.kiedydojade.app..";

    static final String[] REST = {"org.springframework.web..", "org.springframework.http..", "jakarta.ws..",
            "jakarta.servlet.."};
    static final String[] JPA = {"jakarta.persistence..", "javax.persistence..", "org.hibernate..",
            "org.springframework.data.."};
    static final String[] FEIGN = {"feign..", "org.springframework.cloud.openfeign.."};
    static final String[] SPRING = {"org.springframework.."};
    /** Infrastructure a plain-Java package must not touch. */
    static final String[] INFRASTRUCTURE = {"jakarta..", "javax..", "tools.jackson..", "com.fasterxml..", "java.sql..",
            "java.net..", "org.slf4j..", "org.postgresql.."};

    /** Classes named like {@code TripDomain} are domain objects. */
    static final String DOMAIN_SUFFIX = "Domain";
    static final String SERVICE_SUFFIX = "Service";

    static String[] concat(String[]... groups) {
        return java.util.Arrays.stream(groups).flatMap(java.util.Arrays::stream).toArray(String[]::new);
    }
}
