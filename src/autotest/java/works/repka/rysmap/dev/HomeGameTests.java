package works.repka.rysmap.dev;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import works.repka.rysmap.RYSMap;
import works.repka.rysmap.places.PlaceBook;
import works.repka.rysmap.server.MapRules;
import works.repka.rysmap.server.MapServer;
import works.repka.rysmap.server.Places;

/** «Дом здесь» с карты и правило телепорта на тестовом сервере ({@code runGameTestServer}). */
@GameTestHolder(RYSMap.MODID)
@PrefixGameTestTemplate(false)
public final class HomeGameTests {
    private HomeGameTests() {}

    private static boolean set(ServerPlayer p, String dim, double dx) {
        PlaceBook.Place at = PlaceBook.Place.at("", dim, p.getX() + dx, p.getY(), p.getZ(), 0, 0);
        return Places.setHome(p, "", at).ok();
    }

    /** Телепорт только операторам: игрок ставит дом с карты рядом с собой, но не далеко; командой на месте и при «всем» можно. */
    @GameTest(template = "empty", batch = "home_reach")
    public static void homeFromTheMapStaysNear(GameTestHelper h) {
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        MapRules rules = MapServer.rules();
        MapRules.Teleport was = rules.teleport;
        String here = p.level().dimension().location().toString();
        try {
            for (MapRules.Teleport t : new MapRules.Teleport[]{MapRules.Teleport.OPS, MapRules.Teleport.OFF}) {
                rules.teleport = t;
                h.assertTrue(set(p, here, 100), t + ": near");
                h.assertFalse(set(p, here, 200), t + ": far");
                h.assertFalse(set(p, "minecraft:the_nether", 0), t + ": another dimension");
                h.assertTrue(Places.setHome(p, "", null).ok(), t + ": where the player stands");
            }
            rules.teleport = MapRules.Teleport.ALL;
            h.assertTrue(set(p, here, 5000), "ALL: far");
        } finally {
            rules.teleport = was;
            p.server.getPlayerList().remove(p);
        }
        h.succeed();
    }
}
