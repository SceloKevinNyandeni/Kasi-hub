package co.za.kasihub.Domain;

public enum Category {
    SCHOOL_TRANSPORT("School Transport"),
    WORK_TRANSPORT("Work Transport"),
    BACKROOM("Backroom"),
    DAYCARE("Daycare"),
    DRIVING_SCHOOL("Driving School");

    private final String displayName;

    Category(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }
}
