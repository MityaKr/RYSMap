package works.repka.rysmap.server;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** 0.2.20: метки модов с сервера, когда слать игроку новый набор. */
class MarkFeedTest {
    @Test
    void dueOnlyWhenChanged() {
        Object layer = new Object(), a = new Object(), a2 = new Object();
        assertFalse(MarkFeed.Diff.due(null, null, List.of(), List.of()), "пусто и было пусто: не слать");
        assertTrue(MarkFeed.Diff.due(null, null, List.of(layer), List.of(a)), "первый набор");
        assertFalse(MarkFeed.Diff.due(List.of(layer), List.of(a), List.of(layer), List.of(a)), "тот же набор");
        assertTrue(MarkFeed.Diff.due(List.of(layer), List.of(a), List.of(layer), List.of(a2)), "метку заменили");
        assertTrue(MarkFeed.Diff.due(List.of(layer), List.of(a), List.of(), List.of()), "метки ушли: пустой набор гасит их у клиента");
        assertTrue(MarkFeed.Diff.due(List.of(layer), List.of(a), List.of(layer, new Object()), List.of(a)), "появился слой");
    }
}
