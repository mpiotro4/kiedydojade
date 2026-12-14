package pl.kiedydojade.domain.bus;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import pl.kiedydojade.domain.enums.Language;
import pl.kiedydojade.domain.enums.Message;

/**
 * A text for the pages that is built once but read in any language: the message and its arguments, put into words
 * by {@link #text}. An argument may be another note, or a list of notes that are written one after the other.
 */
public record Note(Message message, List<Object> args) {
    /** No text at all. */
    public static final Note NONE = new Note(null, List.of());

    public static Note of(Message message, Object... args) {
        return new Note(message, Arrays.asList(args));
    }

    public boolean isEmpty() {
        return message == null;
    }

    public String text(Language lang) {
        if (isEmpty()) {
            return "";
        }
        return message.text(lang, args.stream().map(a -> render(a, lang)).toArray());
    }

    private static Object render(Object arg, Language lang) {
        if (arg instanceof Note n) {
            return n.text(lang);
        }
        if (arg instanceof List<?> list) {
            return list.stream().map(x -> String.valueOf(render(x, lang))).collect(Collectors.joining());
        }
        return arg;
    }
}
