package com.secretfire.text;

import com.google.gson.Gson;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Translation layer for text that is built in code.
 *
 * <p>Client code asks for a string directly with {@link #s(String)}. Server code and the Rust core
 * cannot know the reader's language, so they embed <em>markers</em> instead:
 * {@code ⟦key⟧} or {@code ⟦key¦arg1¦arg2⟧}. Markers may sit anywhere inside a string and may nest
 * inside arguments. The client turns them into text with {@link #resolve(String)}, and server code
 * that builds chat or item components uses {@link #c(String)}, which keeps the key so every player
 * reads it in their own language. Strings without markers pass through unchanged.</p>
 */
public final class Tx {
    private static final char OPEN = '⟦';
    private static final char CLOSE = '⟧';
    private static final char SEP = '¦';

    private Tx() {
    }

    /** The raw translation of {@code key} in the current language. */
    public static String s(String key) {
        try {
            Language language = Language.getInstance();
            if (language != null && language.has(key)) {
                return language.getOrDefault(key);
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Headless tools and tests run without a language manager.
        }
        return Bundled.TABLE.getOrDefault(key, key);
    }

    /** Builds a marker for server-side text; arguments may themselves contain markers. */
    public static String m(String key, Object... args) {
        StringBuilder out = new StringBuilder().append(OPEN).append(key);
        for (Object arg : args) {
            out.append(SEP).append(arg);
        }
        return out.append(CLOSE).toString();
    }

    public static boolean hasMarkers(String text) {
        return text != null && text.indexOf(OPEN) >= 0;
    }

    /** Replaces every marker with the translated, formatted text. Null stays null. */
    public static String resolve(String text) {
        if (!hasMarkers(text)) {
            return text;
        }
        StringBuilder out = new StringBuilder(text.length());
        for (Part part : parse(text)) {
            if (part.key == null) {
                out.append(part.literal);
            } else {
                Object[] args = new Object[part.args.size()];
                for (int i = 0; i < args.length; i++) {
                    args[i] = resolve(part.args.get(i));
                }
                out.append(format(s(part.key), args));
            }
        }
        return out.toString();
    }

    /** Like {@link Component#literal(String)}, but markers become real translatable components. */
    public static MutableComponent c(String text) {
        if (!hasMarkers(text)) {
            return Component.literal(text);
        }
        List<Part> parts = parse(text);
        if (parts.size() == 1 && parts.get(0).key != null) {
            return translatable(parts.get(0));
        }
        MutableComponent root = Component.empty();
        for (Part part : parts) {
            root.append(part.key == null ? Component.literal(part.literal) : translatable(part));
        }
        return root;
    }

    private static MutableComponent translatable(Part part) {
        Object[] args = new Object[part.args.size()];
        for (int i = 0; i < args.length; i++) {
            String arg = part.args.get(i);
            args[i] = hasMarkers(arg) ? c(arg) : arg;
        }
        return Component.translatable(part.key, args);
    }

    private record Part(String literal, String key, List<String> args) {
    }

    private static List<Part> parse(String text) {
        List<Part> parts = new ArrayList<>();
        StringBuilder literal = new StringBuilder();
        int i = 0;
        int n = text.length();
        while (i < n) {
            char ch = text.charAt(i);
            int end = ch == OPEN ? matchingClose(text, i) : -1;
            if (end < 0) {
                literal.append(ch);
                i++;
                continue;
            }
            if (literal.length() > 0) {
                parts.add(new Part(literal.toString(), null, List.of()));
                literal.setLength(0);
            }
            List<String> fields = new ArrayList<>();
            StringBuilder field = new StringBuilder();
            int depth = 0;
            for (int j = i + 1; j < end; j++) {
                char c = text.charAt(j);
                if (c == OPEN) {
                    depth++;
                } else if (c == CLOSE) {
                    depth--;
                }
                if (c == SEP && depth == 0) {
                    fields.add(field.toString());
                    field.setLength(0);
                } else {
                    field.append(c);
                }
            }
            fields.add(field.toString());
            parts.add(new Part(null, fields.get(0), fields.subList(1, fields.size())));
            i = end + 1;
        }
        if (literal.length() > 0) {
            parts.add(new Part(literal.toString(), null, List.of()));
        }
        return parts;
    }

    private static int matchingClose(String text, int open) {
        int depth = 0;
        for (int i = open; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == OPEN) {
                depth++;
            } else if (c == CLOSE && --depth == 0) {
                return i;
            }
        }
        return -1;
    }

    /** The subset of format syntax Minecraft translations allow: %s, %1$s and %%. Never throws. */
    static String format(String template, Object[] args) {
        StringBuilder out = new StringBuilder(template.length() + 16);
        int next = 0;
        int i = 0;
        int n = template.length();
        while (i < n) {
            char ch = template.charAt(i);
            if (ch != '%' || i + 1 >= n) {
                out.append(ch);
                i++;
                continue;
            }
            if (template.charAt(i + 1) == '%') {
                out.append('%');
                i += 2;
                continue;
            }
            int j = i + 1;
            int index = 0;
            while (j < n && Character.isDigit(template.charAt(j))) {
                index = index * 10 + (template.charAt(j) - '0');
                j++;
            }
            if (j + 1 < n && index > 0 && template.charAt(j) == '$' && template.charAt(j + 1) == 's') {
                out.append(index <= args.length ? String.valueOf(args[index - 1]) : "");
                i = j + 2;
                continue;
            }
            if (template.charAt(i + 1) == 's') {
                out.append(next < args.length ? String.valueOf(args[next++]) : "");
                i += 2;
                continue;
            }
            out.append(ch);
            i++;
        }
        return out.toString();
    }

    /** The mod's own English fallback table, used only where no language manager exists (tests, tools). */
    private static final class Bundled {
        static final Map<String, String> TABLE = load();

        @SuppressWarnings("unchecked")
        private static Map<String, String> load() {
            try (InputStream in = Tx.class.getResourceAsStream("/assets/secretfire/lang/en_us.json")) {
                if (in != null) {
                    try (Reader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                        Map<String, String> table = new Gson().fromJson(reader, Map.class);
                        if (table != null) {
                            return table;
                        }
                    }
                }
            } catch (Exception ignored) {
                // Missing table: keys are shown instead.
            }
            return Map.of();
        }
    }
}
