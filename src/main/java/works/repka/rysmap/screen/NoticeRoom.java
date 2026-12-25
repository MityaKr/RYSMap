package works.repka.rysmap.screen;

/** Место уведомлений в окне карты там, где полотна нет: полоса внизу окна, вкладки сверху остаются видны. */
final class NoticeRoom {
    /** Высота полосы: самая высокая карточка (кнопки, две строки имени и две текста) около 58. */
    static final int H = 62;
    private static final int PAD = 8;
    /** Внизу чужой вкладки стоят её кнопки, итог правки и полоса «Вернуть»: уведомление выше них. */
    static final int TAB_FOOT = 32;

    private NoticeRoom() {}

    /** Настройки: содержимое прокручивается до самого низа. */
    static int[] settings(int wx, int wy, int ww, int wh) {
        return at(wx, wy + wh - 2 - PAD, ww);
    }

    /** Вкладка другого мода. */
    static int[] tab(int wx, int wy, int ww, int wh) {
        return at(wx, wy + wh - TAB_FOOT, ww);
    }

    private static int[] at(int wx, int bottom, int ww) {
        return new int[] {wx + PAD, bottom - H, ww - PAD * 2, H};
    }
}
