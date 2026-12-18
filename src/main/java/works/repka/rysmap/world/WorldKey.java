package works.repka.rysmap.world;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import java.util.zip.CRC32;

/**
 * Ключ мира: имя папки карты в {@code rysmap/}. Сервер с RYSMap (и встроенный сервер одиночной игры) шлёт UUID мира в
 * {@code MapHello}: папка {@code w-<uuid>} не зависит от адреса. Без серверной части одиночная игра даёт имя
 * сохранения ({@code sp-}), сервер даёт адрес ({@code mp-}).
 *
 * @param id   имя папки: только {@code [a-z0-9._-]}
 * @param name что показать игроку: имя сохранения или адрес
 */
public record WorldKey(String id, String name) {
    private static final int MAX = 64;

    public static WorldKey singleplayer(String saveFolder) {
        return new WorldKey("sp-" + name(saveFolder), saveFolder);
    }

    public static WorldKey server(String address) {
        String a = address.trim().toLowerCase(Locale.ROOT);
        if (a.endsWith(":25565")) a = a.substring(0, a.length() - 6);
        return new WorldKey("mp-" + name(a), address.trim());
    }

    /**
     * Ключ сохранения до 0.2.22: не латинские буквы становились {@code _}, и все кириллические имена одной длины
     * давали одну папку («Новый мир» и «Старый мир» оба {@code sp-_________}). Нужен только чтобы найти старую папку.
     */
    public static WorldKey legacySingleplayer(String saveFolder) {
        return new WorldKey("sp-" + safe(saveFolder), saveFolder);
    }

    /** Ключ адреса до 0.2.22 (см. {@link #legacySingleplayer}). */
    public static WorldKey legacyServer(String address) {
        String a = address.trim().toLowerCase(Locale.ROOT);
        if (a.endsWith(":25565")) a = a.substring(0, a.length() - 6);
        return new WorldKey("mp-" + safe(a), address.trim());
    }

    /**
     * Имя сохранения или адреса для папки. Латиница, цифры и знаки как раньше ({@link #safe}), поэтому старые папки
     * таких миров не меняются. Если в имени есть не латинские буквы, кириллица переводится в латиницу и в конце
     * дописывается сумма исходного имени: «Новый мир» даёт {@code novyy_mir-<8 знаков>}, два разных имени не
     * сливаются, даже если перевод совпал или букв в таблице нет (китайское имя даёт {@code _} и сумму).
     */
    public static String name(String s) {
        boolean ascii = true;
        for (int i = 0; i < s.length() && ascii; i++) ascii = s.charAt(i) < 128;
        if (ascii) return safe(s);
        String t = translit(s);
        if (t.length() > MAX - 9) t = t.substring(0, MAX - 9);
        CRC32 crc = new CRC32();
        crc.update(s.getBytes(StandardCharsets.UTF_8));
        return safe(t) + "-" + String.format("%08x", crc.getValue());
    }

    private static final String CYR = "абвгдеёжзийклмнопрстуфхцчшщъыьэюяіїєґў";
    private static final String[] LAT = {"a", "b", "v", "g", "d", "e", "e", "zh", "z", "i", "y", "k", "l", "m", "n", "o", "p",
        "r", "s", "t", "u", "f", "kh", "ts", "ch", "sh", "shch", "", "y", "", "e", "yu", "ya", "i", "yi", "ye", "g", "u"};

    /** Кириллица (русская, украинская, белорусская) латиницей; остальное как есть. */
    static String translit(String s) {
        StringBuilder b = new StringBuilder(s.length() + 8);
        for (char c : s.toLowerCase(Locale.ROOT).toCharArray()) {
            int i = CYR.indexOf(c);
            b.append(i >= 0 ? LAT[i] : String.valueOf(c));
        }
        return b.toString();
    }

    public static WorldKey world(UUID id, String name) {
        return new WorldKey("w-" + id, name);
    }

    /** Имя, годное для папки на любой системе; длинное укорачивается с суммой, чтобы два длинных имени не слились. */
    public static String safe(String s) {
        StringBuilder b = new StringBuilder(s.length());
        for (char c : s.toLowerCase(Locale.ROOT).toCharArray()) {
            b.append((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '.' || c == '-' ? c : '_');
        }
        String out = b.toString();
        while (out.startsWith(".")) out = "_" + out.substring(1);
        if (out.isEmpty()) out = "_";
        if (out.length() > MAX) {
            CRC32 crc = new CRC32();
            crc.update(s.getBytes(StandardCharsets.UTF_8));
            out = out.substring(0, MAX - 9) + "-" + String.format("%08x", crc.getValue());
        }
        return out;
    }
}
