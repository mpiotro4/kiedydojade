package pl.kiedydojade.domain.model;

public enum MatchStatus {
    CONFIRMED("confirmed"), TENTATIVE("tentative"), UNMATCHED("unmatched");

    private final String code;

    MatchStatus(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }
}
