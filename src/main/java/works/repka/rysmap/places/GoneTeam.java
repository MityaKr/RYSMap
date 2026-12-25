package works.repka.rysmap.places;

import java.util.UUID;
import org.jetbrains.annotations.Nullable;

/**
 * Прежняя команда нового UUID, которую перенос с заменой убирает в архив: она из него одного, и он переезжает в другую.
 * Чистый класс, без игры.
 *
 * @param team команда, которой не станет
 * @param into команда, с которой он переезжает
 */
public record GoneTeam(UUID team, UUID into) {
    /**
     * @param teamFrom команда старого, у игрока без команды его UUID
     * @param teamTo   команда нового
     * @param members  сколько игроков в {@code teamTo}
     */
    public static @Nullable GoneTeam of(boolean replace, UUID from, UUID teamFrom, UUID to, UUID teamTo, int members) {
        if (!replace || members != 1 || teamFrom.equals(from) || teamTo.equals(to) || teamFrom.equals(teamTo)) return null;
        return new GoneTeam(teamTo, teamFrom);
    }
}
