package net.ple.format.manifest;

import java.util.List;

/** Entry of {@code settings} (spec §2.10). Type-specific fields are {@code null} when not applicable. */
public final class Setting {

    /** Setting value type. */
    public enum Type {
        STRING("string"), SECRET("secret"), BOOL("bool"), INT("int"), ENUM("enum");

        private final String json;

        Type(String json) {
            this.json = json;
        }

        public String json() {
            return json;
        }

        /** @return the type, or {@code null} for an unknown value */
        public static Type fromJson(String value) {
            for (Type t : values()) {
                if (t.json.equals(value)) {
                    return t;
                }
            }
            return null;
        }
    }

    private final String key;
    private final Type type;
    private final String label;
    private final boolean required;
    private final String description;
    private final Object defaultValue;
    private final Integer maxLength;
    private final Long min;
    private final Long max;
    private final List<String> values;

    /**
     * @param defaultValue {@code String}, {@code Boolean} or {@code Long} matching {@code type}; {@code null} if absent
     * @param maxLength STRING/SECRET only (default applied by the parser)
     * @param min INT only, may be {@code null}
     * @param max INT only, may be {@code null}
     * @param values ENUM only
     */
    public Setting(String key, Type type, String label, boolean required, String description, Object defaultValue,
            Integer maxLength, Long min, Long max, List<String> values) {
        this.key = Lists.require(key, "key");
        this.type = Lists.require(type, "type");
        this.label = Lists.require(label, "label");
        this.required = required;
        this.description = description;
        this.defaultValue = defaultValue;
        this.maxLength = maxLength;
        this.min = min;
        this.max = max;
        this.values = values == null ? null : Lists.copy(values);
    }

    public String key() {
        return key;
    }

    public Type type() {
        return type;
    }

    public boolean isSecret() {
        return type == Type.SECRET;
    }

    public String label() {
        return label;
    }

    public boolean required() {
        return required;
    }

    /** Description, or {@code null}. */
    public String description() {
        return description;
    }

    /** Default value ({@code String}/{@code Boolean}/{@code Long}), or {@code null}. */
    public Object defaultValue() {
        return defaultValue;
    }

    public Integer maxLength() {
        return maxLength;
    }

    public Long min() {
        return min;
    }

    public Long max() {
        return max;
    }

    /** Allowed values for ENUM, otherwise {@code null}. */
    public List<String> values() {
        return values;
    }
}
