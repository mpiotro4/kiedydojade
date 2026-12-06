package pl.kiedydojade.domain.model;

import java.time.Instant;
import java.util.List;

/** Our trip matching compared with GTFS-RT, as the agreement page shows it. Counts are null when there are no rows. */
public record AgreementStats(Counts counts, List<StatusAgreement> byStatus, List<Mismatch> mismatches,
                             List<ReasonCount> unmatchedReasons, List<FilterCount> filterCounts) {

    public record Counts(long total, Long both, Long agree, Long disagree, Long onlyOurs, Long onlyRt, Long neither,
                         Instant first, Instant last) {}

    public record StatusAgreement(String matchStatus, long n, Long agree, Long withRt) {}

    /** One run of consecutive disagreements of one vehicle. */
    public record Mismatch(String vehicle, String brigade, String ourTripId, String rtTripId, String matchStatus,
                           Instant fromTime, Instant toTime, long n, double lat, double lon) {}

    public record ReasonCount(String matchReason, long n) {}

    public record FilterCount(String filterStatus, long n) {}
}
