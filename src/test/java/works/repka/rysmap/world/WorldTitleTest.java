package works.repka.rysmap.world;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class WorldTitleTest {
    private static final String GENERIC = "Сервер Minecraft";

    @Test
    void ownNameWins() {
        assertEquals("Завод", WorldTitle.pick(" Завод ", "Привет", GENERIC));
    }

    @Test
    void genericNameGivesWayToMotd() {
        assertEquals("Двигатель Разрушения", WorldTitle.pick(GENERIC, "§6Двигатель §lРазрушения\nзаходи", GENERIC));
        assertEquals("Engine", WorldTitle.pick("Minecraft Server", "Engine", GENERIC), "имя записано на другом языке игры");
        assertEquals("вторая", WorldTitle.pick("", "\n вторая", GENERIC));
    }

    @Test
    void nothingHonestIsEmpty() {
        assertEquals("", WorldTitle.pick(GENERIC, "A Minecraft Server", GENERIC));
        assertEquals("", WorldTitle.pick(null, null, GENERIC));
        assertEquals("", WorldTitle.pick("", "x".repeat(61), GENERIC), "простыня в шапку не идёт");
    }
}
