package works.repka.rysmap.places;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Чью команду убирает перенос с заменой: только прежнюю команду нового из него одного. */
class GoneTeamTest {
    static final UUID OLD = new UUID(0, 1), FRESH = new UUID(0, 2), A = new UUID(0, 10), B = new UUID(0, 11);

    @Test
    void onlyTeamOfOneOnReplace() {
        assertEquals(new GoneTeam(B, A), GoneTeam.of(true, OLD, A, FRESH, B, 1));
        assertNull(GoneTeam.of(false, OLD, A, FRESH, B, 1), "без замены команда остаётся");
        assertNull(GoneTeam.of(true, OLD, A, FRESH, B, 2), "в команде есть другие");
        assertNull(GoneTeam.of(true, OLD, OLD, FRESH, B, 1), "старый без команды: конфликта нет");
        assertNull(GoneTeam.of(true, OLD, A, FRESH, FRESH, 1), "у нового команды нет");
        assertNull(GoneTeam.of(true, OLD, A, FRESH, A, 1), "оба в одной");
    }
}
