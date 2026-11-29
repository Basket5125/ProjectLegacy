package net.ple.format.json;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Small immutable JSON tree for documents that are validated field by field (manifest, repository index).
 * Numbers keep their literal text so integer/range checks never lose precision. Object members keep
 * document order; duplicate keys are reported by {@link JsonTree} and only the first occurrence is kept.
 */
public abstract class JsonNode {

    /** JSON value kind. */
    public enum Kind { OBJECT, ARRAY, STRING, NUMBER, BOOLEAN, NULL }

    private JsonNode() {
    }

    public abstract Kind kind();

    /** Name used in "expected X but was Y" messages. */
    public final String typeName() {
        switch (kind()) {
            case OBJECT:
                return "object";
            case ARRAY:
                return "array";
            case STRING:
                return "string";
            case NUMBER:
                return "number";
            case BOOLEAN:
                return "boolean";
            default:
                return "null";
        }
    }

    /** JSON object; member order is document order. */
    public static final class Obj extends JsonNode {
        private final Map<String, JsonNode> members;

        Obj(LinkedHashMap<String, JsonNode> members) {
            this.members = Collections.unmodifiableMap(members);
        }

        @Override
        public Kind kind() {
            return Kind.OBJECT;
        }

        public Map<String, JsonNode> members() {
            return members;
        }

        /** Member value, or {@code null} if absent. */
        public JsonNode get(String name) {
            return members.get(name);
        }
    }

    /** JSON array. */
    public static final class Arr extends JsonNode {
        private final List<JsonNode> items;

        Arr(ArrayList<JsonNode> items) {
            this.items = Collections.unmodifiableList(items);
        }

        @Override
        public Kind kind() {
            return Kind.ARRAY;
        }

        public List<JsonNode> items() {
            return items;
        }
    }

    /** JSON string. */
    public static final class Str extends JsonNode {
        private final String value;

        Str(String value) {
            this.value = value;
        }

        @Override
        public Kind kind() {
            return Kind.STRING;
        }

        public String value() {
            return value;
        }
    }

    /** JSON number with its literal text (e.g. {@code -12}, {@code 1.5e3}). */
    public static final class Num extends JsonNode {
        private final String literal;

        Num(String literal) {
            this.literal = literal;
        }

        @Override
        public Kind kind() {
            return Kind.NUMBER;
        }

        public String literal() {
            return literal;
        }

        /** True if the literal is an integer without fraction or exponent. */
        public boolean isIntegerLiteral() {
            int start = literal.startsWith("-") ? 1 : 0;
            if (start == literal.length()) {
                return false;
            }
            for (int i = start; i < literal.length(); i++) {
                char c = literal.charAt(i);
                if (c < '0' || c > '9') {
                    return false;
                }
            }
            return true;
        }

        /**
         * Integer value if the literal is an integer within {@code [Long.MIN_VALUE, Long.MAX_VALUE]}.
         *
         * @return the value, or {@code null} if not an integer literal or out of long range
         */
        public Long longValue() {
            if (!isIntegerLiteral() || literal.length() > 20) {
                return null;
            }
            try {
                return Long.valueOf(literal);
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /** JSON {@code true}/{@code false}. */
    public static final class Bool extends JsonNode {
        static final Bool TRUE = new Bool(true);
        static final Bool FALSE = new Bool(false);

        private final boolean value;

        private Bool(boolean value) {
            this.value = value;
        }

        @Override
        public Kind kind() {
            return Kind.BOOLEAN;
        }

        public boolean value() {
            return value;
        }
    }

    /** JSON {@code null}. */
    public static final class Null extends JsonNode {
        static final Null INSTANCE = new Null();

        private Null() {
        }

        @Override
        public Kind kind() {
            return Kind.NULL;
        }
    }
}
