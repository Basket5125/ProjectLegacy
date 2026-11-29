package net.ple.format.resolve;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import net.ple.format.version.VersionRange;

/**
 * One transaction for the resolver: a list of operations resolved together, plus the cascade option.
 * Build with {@link #builder()}.
 */
public final class Request {

    /** Kind of operation. */
    public enum Kind { INSTALL, INSTALL_FILE, UPDATE, UPDATE_ALL, ENABLE, DISABLE, UNINSTALL }

    /** One requested operation. */
    public static final class Operation {
        private final Kind kind;
        private final String id;
        private final VersionRange range;
        private final AvailablePackage file;

        Operation(Kind kind, String id, VersionRange range, AvailablePackage file) {
            this.kind = kind;
            this.id = id;
            this.range = range;
            this.file = file;
        }

        public Kind kind() {
            return kind;
        }

        /** Target package id; {@code null} for UPDATE_ALL. */
        public String id() {
            return id;
        }

        /** Requested range for INSTALL ({@link VersionRange#ANY} if none), otherwise {@code null}. */
        public VersionRange range() {
            return range;
        }

        /** The forced package for INSTALL_FILE, otherwise {@code null}. */
        public AvailablePackage file() {
            return file;
        }

        @Override
        public String toString() {
            switch (kind) {
                case UPDATE_ALL:
                    return "update-all";
                case INSTALL_FILE:
                    return "install-file " + file;
                case INSTALL:
                    return "install " + id + (range == VersionRange.ANY ? "" : " " + range);
                default:
                    return kind.name().toLowerCase(java.util.Locale.US) + " " + id;
            }
        }
    }

    private final List<Operation> operations;
    private final boolean cascade;

    private Request(List<Operation> operations, boolean cascade) {
        this.operations = Collections.unmodifiableList(new ArrayList<Operation>(operations));
        this.cascade = cascade;
    }

    public static Builder builder() {
        return new Builder();
    }

    public List<Operation> operations() {
        return operations;
    }

    /**
     * If true, enabled packages that would lose a dependency are disabled too (or removed, when the dependency
     * is being removed) instead of refusing with {@code has-dependents}.
     */
    public boolean cascade() {
        return cascade;
    }

    @Override
    public String toString() {
        return operations + (cascade ? " cascade" : "");
    }

    /** Fluent builder; operations are resolved as one transaction. */
    public static final class Builder {
        private final List<Operation> operations = new ArrayList<Operation>();
        private boolean cascade;

        Builder() {
        }

        /** Install (and enable) the highest compatible version of {@code id}. */
        public Builder install(String id) {
            return install(id, VersionRange.ANY);
        }

        /** Install (and enable) the highest compatible version of {@code id} within {@code range}. */
        public Builder install(String id, VersionRange range) {
            operations.add(new Operation(Kind.INSTALL, requireId(id), range == null ? VersionRange.ANY : range, null));
            return this;
        }

        /** Install (and enable) exactly this package, replacing any installed version (downgrade allowed). */
        public Builder installFile(AvailablePackage file) {
            if (file == null) {
                throw new IllegalArgumentException("file must not be null");
            }
            operations.add(new Operation(Kind.INSTALL_FILE, file.id(), null, file));
            return this;
        }

        /** Update an installed package to the highest compatible newer version, if any. */
        public Builder update(String id) {
            operations.add(new Operation(Kind.UPDATE, requireId(id), null, null));
            return this;
        }

        /** Update every installed package where possible (each update is best-effort). */
        public Builder updateAll() {
            operations.add(new Operation(Kind.UPDATE_ALL, null, null, null));
            return this;
        }

        public Builder enable(String id) {
            operations.add(new Operation(Kind.ENABLE, requireId(id), null, null));
            return this;
        }

        public Builder disable(String id) {
            operations.add(new Operation(Kind.DISABLE, requireId(id), null, null));
            return this;
        }

        public Builder uninstall(String id) {
            operations.add(new Operation(Kind.UNINSTALL, requireId(id), null, null));
            return this;
        }

        /** See {@link Request#cascade()}. */
        public Builder cascade(boolean cascade) {
            this.cascade = cascade;
            return this;
        }

        public Request build() {
            if (operations.isEmpty()) {
                throw new IllegalStateException("Request has no operations");
            }
            return new Request(operations, cascade);
        }

        private static String requireId(String id) {
            if (id == null || id.length() == 0) {
                throw new IllegalArgumentException("Package id must not be empty");
            }
            return id;
        }
    }
}
