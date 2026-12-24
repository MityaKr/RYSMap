package works.repka.rysmap.places;

/**
 * Дом с карты («Дом здесь») и правило телепорта (решение автора 24.12): кому правило телепорт с карты не даёт, тот ставит
 * дом с карты только рядом с собой, иначе «Дом здесь» и «Домой» заменяли бы телепорт куда угодно. Чистая часть без игры,
 * одна на сервер (отказ) и клиент (серый пункт меню).
 */
public final class HomeReach {
    /** Дальше этого по горизонтали дом с карты без права телепорта не ставится. */
    public static final int NEAR = 128;

    private HomeReach() {}

    /**
     * @param free    игрок оператор или правило телепорта его пускает: предела нет
     * @param sameDim игрок в измерении, куда ставят дом
     */
    public static boolean allowed(boolean free, boolean sameDim, double px, double pz, double x, double z) {
        if (free) return true;
        double dx = x - px, dz = z - pz;
        return sameDim && dx * dx + dz * dz <= (double) NEAR * NEAR;
    }
}
