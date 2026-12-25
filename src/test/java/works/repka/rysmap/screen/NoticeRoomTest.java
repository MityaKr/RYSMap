package works.repka.rysmap.screen;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Уведомление в настройках карты и на чужой вкладке стоит внизу и не закрывает вкладки. */
class NoticeRoomTest {
    /** Обычное окно и сжатое на экране 480×270. */
    private static final int[][] WINDOWS = {{20, 18, 600, 364}, {8, 8, 464, 254}};

    @Test
    void settingsTabsStayVisible() {
        for (int[] w : WINDOWS) {
            int[] a = NoticeRoom.settings(w[0], w[1], w[2], w[3]);
            // шапка 28, «Назад» и ряд вкладок настроек до 36 под ней
            assertTrue(a[1] >= w[1] + MapScreen.HEADER + 36);
            fits(a, w);
        }
    }

    @Test
    void otherTabKeepsItsPagesAndButtons() {
        for (int[] w : WINDOWS) {
            int[] a = NoticeRoom.tab(w[0], w[1], w[2], w[3]);
            // ряд страниц вкладки под шапкой окна
            assertTrue(a[1] >= w[1] + MapScreen.HEADER + 26);
            // полоса «Вернуть» внизу занимает 30, кнопка 24
            assertTrue(a[1] + a[3] <= w[1] + w[3] - 30);
            fits(a, w);
        }
    }

    private static void fits(int[] a, int[] w) {
        assertTrue(a[0] >= w[0] && a[0] + a[2] <= w[0] + w[2] && a[1] + a[3] <= w[1] + w[3]);
        assertTrue(a[2] >= 160 && a[3] >= 58);
    }
}
