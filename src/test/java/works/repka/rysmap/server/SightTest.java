package works.repka.rysmap.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import works.repka.rysmap.server.MapRules.Players;

/** Кого видно на карте и кого зовут без вопроса: чистые правила без игры. */
class SightTest {
    /** «Скрывать мои координаты» сильнее любого правила: и для своих, и для союза, и при «Все и везде». */
    @Test
    void hiddenIsHiddenFromEveryone() {
        for (Players rule : Players.values()) {
            for (boolean same : new boolean[] {true, false}) {
                for (boolean ally : new boolean[] {true, false}) assertFalse(Sight.visible(rule, same, ally, false, true), rule + " " + same + " " + ally);
            }
        }
    }

    /** Остальное как было: свои всегда, союзники от правила «Союз», прочие при «Все и везде», невидимых чужие не видят. */
    @Test
    void rulesStayForTheRest() {
        for (Players rule : Players.values()) {
            assertTrue(Sight.visible(rule, true, false, true, false), "своего видно и под зельем");
            assertEquals(rule == Players.ALL, Sight.visible(rule, false, false, false, false));
            assertEquals(rule == Players.ALL || rule == Players.ALLIES, Sight.visible(rule, false, true, false, false));
            assertFalse(Sight.visible(rule, false, true, true, false));
        }
    }

    /** Список скрытых шлётся при перемене, пустой только после непустого. */
    @Test
    void hiddenListIsSentOnChange() {
        List<UUID> one = List.of(UUID.randomUUID());
        assertFalse(Sight.dueHidden(null, List.of()));
        assertTrue(Sight.dueHidden(null, one));
        assertFalse(Sight.dueHidden(one, List.copyOf(one)));
        assertTrue(Sight.dueHidden(one, List.of()), "перестал скрывать: его снова видно");
        assertFalse(Sight.dueHidden(List.of(), List.of()));
    }

    /** «Позвать к себе» спрашивает и товарища; к нему без вопроса только с правом и если он не скрывает, где он. */
    @Test
    void summonAlwaysAsks() {
        for (boolean mates : new boolean[] {true, false}) for (boolean right : new boolean[] {true, false}) assertFalse(Sight.direct(true, mates, right, false));
        assertTrue(Sight.direct(false, true, true, false));
        assertFalse(Sight.direct(false, true, false, false));
        assertFalse(Sight.direct(false, false, true, false));
        assertFalse(Sight.direct(false, true, true, true));
    }
}
