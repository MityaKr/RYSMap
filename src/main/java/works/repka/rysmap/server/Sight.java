package works.repka.rysmap.server;

import java.util.List;
import java.util.UUID;

/** Правила «кто кого видит на карте» и «кого переносят без вопроса»: чистый расчёт без игры, под JUnit. */
final class Sight {
    private Sight() {}

    /**
     * Видно ли место игрока получателю. Скрытое не видно никому, своя команда видна всегда, остальных решает правило сервера.
     *
     * @param same своя команда, {@code ally} союзник, {@code invisible} зелье невидимости
     */
    static boolean visible(MapRules.Players rule, boolean same, boolean ally, boolean invisible, boolean hides) {
        if (hides) return false;
        if (same) return true;
        if (invisible) return false;
        return rule == MapRules.Players.ALL || rule == MapRules.Players.ALLIES && ally;
    }

    /** Список скрытых уходит, когда он другой; пустой только тому, у кого был непустой. */
    static boolean dueHidden(@org.jetbrains.annotations.Nullable List<UUID> last, List<UUID> now) {
        return last == null ? !now.isEmpty() : !last.equals(now);
    }

    /**
     * Переносить ли без вопроса: только самого просящего, к своему по команде, с правом команды и если тот не скрывает, где он.
     * Товарищу, которого зовут к себе, вопрос приходит всегда.
     */
    static boolean direct(boolean here, boolean mates, boolean right, boolean hides) {
        return !here && mates && right && !hides;
    }
}
