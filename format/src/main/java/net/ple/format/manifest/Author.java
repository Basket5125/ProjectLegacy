package net.ple.format.manifest;

/** {@code author} object (spec §2.1). */
public final class Author {

    private final String name;
    private final String contact;

    /** @param contact may be {@code null} */
    public Author(String name, String contact) {
        this.name = Lists.require(name, "name");
        this.contact = contact;
    }

    public String name() {
        return name;
    }

    /** Contact string, or {@code null} if absent. */
    public String contact() {
        return contact;
    }
}
