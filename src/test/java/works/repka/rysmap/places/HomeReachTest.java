package works.repka.rysmap.places;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HomeReachTest {
    @Test
    void withoutTeleportOnlyNearby() {
        assertTrue(HomeReach.allowed(false, true, 1000, -500, 1000 + 128, -500), "ровно 128");
        assertFalse(HomeReach.allowed(false, true, 1000, -500, 1000 + 128.5, -500));
        assertFalse(HomeReach.allowed(false, true, 0, 0, 100, 100), "по прямой 141");
        assertFalse(HomeReach.allowed(false, false, 0, 0, 1, 1), "другое измерение");
        assertFalse(HomeReach.allowed(false, true, 0, 0, Double.NaN, 0));
        assertFalse(HomeReach.allowed(false, true, 0, 0, 1e300, 0));
    }

    @Test
    void withTeleportAnywhere() {
        assertTrue(HomeReach.allowed(true, true, 0, 0, 25_000, 0));
        assertTrue(HomeReach.allowed(true, false, 0, 0, 25_000, 0));
    }
}
