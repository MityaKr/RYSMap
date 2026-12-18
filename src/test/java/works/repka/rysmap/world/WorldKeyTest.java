package works.repka.rysmap.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Ключи миров и переезд папок (ошибка 18.12: новый «Новый мир» получил карту удалённого мира с тем же именем). */
class WorldKeyTest {
    @TempDir
    Path maps;

    @Test
    void cyrillicNamesDoNotCollide() {
        String a = WorldKey.singleplayer("Новый мир").id(), b = WorldKey.singleplayer("Старый мир").id();
        assertTrue(a.startsWith("sp-novyy_mir-"), a);
        assertTrue(b.startsWith("sp-staryy_mir-"), b);
        assertNotEquals(a, b);
        // раньше оба давали одну папку
        assertEquals(WorldKey.legacySingleplayer("Новый мир").id(), WorldKey.legacySingleplayer("Тихий мир").id());
        assertEquals("sp-_________", WorldKey.legacySingleplayer("Новый мир").id());
        // перевод совпал, а имена разные: сумма разводит
        assertNotEquals(WorldKey.singleplayer("Ель").id(), WorldKey.singleplayer("Єль").id());
        assertNotEquals(WorldKey.singleplayer("世界").id(), WorldKey.singleplayer("天地").id());
        assertTrue(WorldKey.singleplayer("世界").id().matches("sp-[a-z0-9._-]+"), WorldKey.singleplayer("世界").id());
        assertEquals(WorldKey.singleplayer("Новый мир").id(), WorldKey.singleplayer("Новый мир").id(), "ключ постоянный");
    }

    @Test
    void latinNamesKeepOldFolders() {
        for (String n : new String[] {"New World", "sync-check", "rysmap_migrate_19a", "..hidden", "x".repeat(200)})
            assertEquals(WorldKey.legacySingleplayer(n).id(), WorldKey.singleplayer(n).id(), n);
        assertEquals(WorldKey.legacyServer("Play.Example.org:25565").id(), WorldKey.server("Play.Example.org:25565").id());
        assertEquals("mp-127.0.0.1_25567", WorldKey.server("127.0.0.1:25567").id());
    }

    @Test
    void longCyrillicNameFits() {
        String id = WorldKey.singleplayer("Очень длинное имя мира ".repeat(10)).id();
        assertTrue(id.length() <= 3 + 64, id);
        assertTrue(id.matches("sp-[a-z0-9._-]+"), id);
    }

    @Test
    void translitTable() {
        assertEquals("shchuka zhuk ezh", WorldKey.translit("Щука жук ёж"));
        assertEquals("novyy mir", WorldKey.translit("Новый мир"));
        assertEquals("yizhak", WorldKey.translit("Їжак"));
    }

    @Test
    void adoptNeverTakesAnotherWorldsFolder() throws Exception {
        WorldKey old = WorldKey.world(new UUID(1, 1), "Новый мир"), fresh = WorldKey.world(new UUID(2, 2), "Новый мир");
        Files.createDirectories(maps.resolve(old.id()).resolve("minecraft").resolve("overworld"));
        Files.writeString(maps.resolve(old.id()).resolve("minecraft/overworld/r.0.0.rmap"), "old", StandardCharsets.UTF_8);
        String r = MapStore.adopt(maps, old, fresh);
        assertTrue(r.contains("another world"), r);
        assertTrue(Files.isRegularFile(maps.resolve(old.id()).resolve("minecraft/overworld/r.0.0.rmap")), "карта старого мира на месте");
        assertFalse(Files.exists(maps.resolve(fresh.id())), "новый мир не получил чужую карту");
    }

    @Test
    void adoptMovesFallbackFolder() throws Exception {
        WorldKey sp = WorldKey.server("play.example.org"), w = WorldKey.world(new UUID(3, 3), "srv");
        Files.createDirectories(maps.resolve(sp.id()));
        assertTrue(MapStore.adopt(maps, sp, w).contains("moved"));
        assertTrue(Files.isDirectory(maps.resolve(w.id())));
        assertTrue(Files.readString(maps.resolve(w.id()).resolve("world.json")).contains(sp.id()));
    }

    @Test
    void legacyFolderOnlyForTheSameWorld() throws Exception {
        Path dir = maps.resolve("sp-_________");
        Files.createDirectories(dir);
        long mapMade = 1_796_714_616L; // 08.12
        Files.writeString(dir.resolve("world.json"), "{\"v\":1,\"name\":\"Новый мир\",\"created\":" + mapMade + "}", StandardCharsets.UTF_8);
        // старое сохранение (создано до своей карты): берёт
        assertTrue(MapStore.legacyFits(dir, "Новый мир", mapMade - 30, 120));
        // новый мир 18.12 с тем же именем: карта старше сохранения, не берёт
        assertFalse(MapStore.legacyFits(dir, "Новый мир", 1_797_588_905L, 120));
        // другое имя мира той же длины: не берёт
        assertFalse(MapStore.legacyFits(dir, "Тихий мир", mapMade - 30, 120));
        // время сохранения неизвестно: не берёт
        assertFalse(MapStore.legacyFits(dir, "Новый мир", 0, 120));
        // папка уже знает свой UUID: не берёт
        Files.writeString(dir.resolve("world.json"), "{\"v\":1,\"name\":\"Новый мир\",\"created\":" + mapMade + ",\"world\":\"x\"}", StandardCharsets.UTF_8);
        assertFalse(MapStore.legacyFits(dir, "Новый мир", mapMade - 30, 120));
        assertFalse(MapStore.legacyFits(maps.resolve("nothing"), "Новый мир", mapMade - 30, 120));
    }
}
