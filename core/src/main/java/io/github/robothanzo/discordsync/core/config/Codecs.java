package io.github.robothanzo.discordsync.core.config;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** The value types a config option can have. */
public final class Codecs {

    private static final Pattern SNOWFLAKE = Pattern.compile("\\d{15,21}");

    private Codecs() {
    }

    // ---- boolean ----

    public static final ConfigOption.Codec<Boolean> BOOLEAN = new ConfigOption.Codec<Boolean>() {
        @Override
        public Boolean fromYaml(Object raw) throws ConfigException {
            if (raw instanceof Boolean) {
                return (Boolean) raw;
            }
            return parse(String.valueOf(raw));
        }

        @Override
        public Boolean parse(String input) throws ConfigException {
            String s = input.trim().toLowerCase(Locale.ROOT);
            if (s.equals("true") || s.equals("yes") || s.equals("on")) {
                return Boolean.TRUE;
            }
            if (s.equals("false") || s.equals("no") || s.equals("off")) {
                return Boolean.FALSE;
            }
            throw new ConfigException("expected true or false but got '" + input + "'");
        }

        @Override
        public String toYaml(Boolean value) {
            return value.toString();
        }

        @Override
        public String display(Boolean value) {
            return value.toString();
        }

        @Override
        public List<String> suggestions() {
            return Arrays.asList("true", "false");
        }

        @Override
        public String typeName() {
            return "true or false";
        }
    };

    // ---- integer ----

    public static ConfigOption.Codec<Integer> integer(final int min, final int max) {
        return new ConfigOption.Codec<Integer>() {
            @Override
            public Integer fromYaml(Object raw) throws ConfigException {
                if (raw instanceof Number) {
                    return check(((Number) raw).longValue());
                }
                return parse(String.valueOf(raw));
            }

            @Override
            public Integer parse(String input) throws ConfigException {
                long value;
                try {
                    value = Long.parseLong(input.trim());
                } catch (NumberFormatException e) {
                    throw new ConfigException("expected a whole number but got '" + input + "'");
                }
                return check(value);
            }

            private Integer check(long value) throws ConfigException {
                if (value < min || value > max) {
                    throw new ConfigException("must be between " + min + " and " + max + " but was " + value);
                }
                return (int) value;
            }

            @Override
            public String toYaml(Integer value) {
                return value.toString();
            }

            @Override
            public String display(Integer value) {
                return value.toString();
            }

            @Override
            public List<String> suggestions() {
                return Collections.emptyList();
            }

            @Override
            public String typeName() {
                return "whole number " + min + "-" + max;
            }
        };
    }

    // ---- free text ----

    public static final ConfigOption.Codec<String> STRING = new ConfigOption.Codec<String>() {
        @Override
        public String fromYaml(Object raw) {
            return raw == null ? "" : String.valueOf(raw);
        }

        @Override
        public String parse(String input) {
            return input;
        }

        @Override
        public String toYaml(String value) {
            return quote(value);
        }

        @Override
        public String display(String value) {
            return value.replace("\n", "\\n");
        }

        @Override
        public List<String> suggestions() {
            return Collections.emptyList();
        }

        @Override
        public String typeName() {
            return "text";
        }
    };

    // ---- Discord snowflake id (empty = unset) ----

    public static final ConfigOption.Codec<String> SNOWFLAKE_ID = new ConfigOption.Codec<String>() {
        @Override
        public String fromYaml(Object raw) throws ConfigException {
            return raw == null ? "" : parse(String.valueOf(raw));
        }

        @Override
        public String parse(String input) throws ConfigException {
            String s = input.trim();
            if (s.isEmpty() || s.equals("0")) {
                return "";
            }
            if (!SNOWFLAKE.matcher(s).matches()) {
                throw new ConfigException("'" + input + "' is not a Discord id (a 17-20 digit number; "
                    + "enable Developer Mode in Discord and use Copy ID)");
            }
            return s;
        }

        @Override
        public String toYaml(String value) {
            return quote(value);
        }

        @Override
        public String display(String value) {
            return value;
        }

        @Override
        public List<String> suggestions() {
            return Collections.emptyList();
        }

        @Override
        public String typeName() {
            return "Discord id";
        }
    };

    // ---- enum ----

    public static <E extends Enum<E>> ConfigOption.Codec<E> enumeration(final Class<E> type) {
        return new ConfigOption.Codec<E>() {
            @Override
            public E fromYaml(Object raw) throws ConfigException {
                // YAML 1.1 turns an unquoted OFF/ON/NO/YES into a boolean ("the Norway problem"), so an admin who
                // types `whitelist-mode: off` hands us Boolean.FALSE. Read it back as the word they meant.
                if (raw instanceof Boolean) {
                    return parse(((Boolean) raw) ? "ON" : "OFF");
                }
                return parse(String.valueOf(raw));
            }

            @Override
            public E parse(String input) throws ConfigException {
                String normalized = input.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
                for (E constant : type.getEnumConstants()) {
                    if (constant.name().equals(normalized)) {
                        return constant;
                    }
                }
                throw new ConfigException("'" + input + "' is not valid; expected one of " + suggestions());
            }

            @Override
            public String toYaml(E value) {
                // Quoted on purpose: a bare OFF would be read back as the boolean false by YAML 1.1 parsers.
                return quote(value.name());
            }

            @Override
            public String display(E value) {
                return value.name();
            }

            @Override
            public List<String> suggestions() {
                List<String> names = new ArrayList<String>();
                for (E constant : type.getEnumConstants()) {
                    names.add(constant.name());
                }
                return names;
            }

            @Override
            public String typeName() {
                return "one of " + suggestions();
            }
        };
    }

    // ---- lists ----

    /** A list of free text entries. */
    public static final ConfigOption.Codec<List<String>> STRING_LIST = listCodec(false);

    /** A list of Discord ids. */
    public static final ConfigOption.Codec<List<String>> SNOWFLAKE_LIST = listCodec(true);

    private static ConfigOption.Codec<List<String>> listCodec(final boolean snowflakes) {
        return new ConfigOption.Codec<List<String>>() {
            @Override
            public List<String> fromYaml(Object raw) throws ConfigException {
                List<String> out = new ArrayList<String>();
                if (raw == null) {
                    return out;
                }
                if (raw instanceof List) {
                    for (Object item : (List<?>) raw) {
                        addEntry(out, String.valueOf(item));
                    }
                    return out;
                }
                return parse(String.valueOf(raw));
            }

            @Override
            public List<String> parse(String input) throws ConfigException {
                List<String> out = new ArrayList<String>();
                for (String part : input.split(",")) {
                    addEntry(out, part);
                }
                return out;
            }

            private void addEntry(List<String> out, String entry) throws ConfigException {
                String s = entry.trim();
                if (s.isEmpty()) {
                    return;
                }
                if (snowflakes && !SNOWFLAKE.matcher(s).matches()) {
                    throw new ConfigException("'" + s + "' is not a Discord id (a 17-20 digit number)");
                }
                if (!out.contains(s)) {
                    out.add(s);
                }
            }

            @Override
            public String toYaml(List<String> value) {
                if (value.isEmpty()) {
                    return "[]";
                }
                StringBuilder sb = new StringBuilder("[");
                for (int i = 0; i < value.size(); i++) {
                    if (i > 0) {
                        sb.append(", ");
                    }
                    sb.append(quote(value.get(i)));
                }
                return sb.append(']').toString();
            }

            @Override
            public String display(List<String> value) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < value.size(); i++) {
                    if (i > 0) {
                        sb.append(", ");
                    }
                    sb.append(value.get(i));
                }
                return sb.toString();
            }

            @Override
            public List<String> suggestions() {
                return Collections.emptyList();
            }

            @Override
            public String typeName() {
                return snowflakes ? "comma separated Discord ids" : "comma separated list";
            }
        };
    }

    /** Quotes a string as a YAML double-quoted scalar. */
    public static String quote(String value) {
        StringBuilder sb = new StringBuilder(value.length() + 2).append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '\\':
                    sb.append("\\\\");
                    break;
                case '"':
                    sb.append("\\\"");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.append('"').toString();
    }
}
