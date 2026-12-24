package works.repka.rysmap.world;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Имя мира в шапке карты (0.2.25): что честно знает клиент. Сервер из списка без имени игра зовёт «Сервер Minecraft», это не
 * имя: тогда берётся приветствие сервера (MOTD, приходит при входе), а если и оно из коробки, имени нет и в шапке одна «Карта».
 * Чистая Java.
 */
public final class WorldTitle {
    private WorldTitle() {}

    private static final int LONG = 60;
    private static final Pattern CODES = Pattern.compile("§.");

    /**
     * @param name    имя сервера из списка
     * @param motd    приветствие сервера, может быть из двух строк
     * @param generic как игра зовёт сервер без имени на языке игрока
     * @return имя или пусто
     */
    public static String pick(String name, String motd, String generic) {
        String n = clean(name);
        if (named(n, generic)) return n;
        for (String line : (motd == null ? "" : motd).split("\n")) {
            String m = clean(line);
            if (named(m, generic)) return m.length() > LONG ? "" : m;
        }
        return "";
    }

    private static String clean(String s) {
        return s == null ? "" : CODES.matcher(s).replaceAll("").strip();
    }

    private static boolean named(String s, String generic) {
        String l = s.toLowerCase(Locale.ROOT);
        return !s.isEmpty() && !s.equalsIgnoreCase(clean(generic)) && !l.equals("minecraft server") && !l.equals("a minecraft server");
    }
}
