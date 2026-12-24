package works.repka.rysmap.dev;

import java.lang.reflect.Field;
import java.util.Collection;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import works.repka.ryscore.travel.TravelApi;
import works.repka.rysmap.RYSMap;
import works.repka.rysmap.server.Travel;

/**
 * Телепорт в несозданный чанк на тестовом сервере ({@code runGameTestServer}): вызов возвращается сразу, чанк создаётся в
 * фоне, игрок переносится потом, вышедший игрок загрузку отменяет. Тики идут без пауз, поэтому сроки в тиках большие.
 */
@GameTestHolder(RYSMap.MODID)
@PrefixGameTestTemplate(false)
public final class TravelGameTests {
    private TravelGameTests() {}

    private static TravelApi.Result go(ServerPlayer p, ServerLevel to, int x, int y, int z) {
        return TravelApi.get().teleport(p, TravelApi.Trip.to(TravelApi.Spot.of(to, x + 0.5, y, z + 0.5)).reason(TravelApi.Reason.STAFF)
            .skipCooldown().skipWarmup().skipClaims().build());
    }

    private static boolean ready(ServerLevel level, int x, int z) {
        return level.getChunkSource().getChunkNow(x >> 4, z >> 4) != null;
    }

    private static int waiting() throws ReflectiveOperationException {
        Field f = Travel.class.getDeclaredField("pending");
        f.setAccessible(true);
        Object v = f.get(Travel.INSTANCE);
        return v instanceof Map<?, ?> m ? m.size() : ((Collection<?>) v).size();
    }

    private static void leave(ServerPlayer p) {
        p.server.getPlayerList().remove(p);
    }

    /** Незер, настоящая генерация: замер вызова и самого долгого тика до прибытия (строка {@code [travel]} в логе). */
    @GameTest(template = "empty", timeoutTicks = 2_000_000, batch = "travel_nether")
    public static void newChunkDoesNotHoldTheServer(GameTestHelper h) {
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        ServerLevel nether = p.server.getLevel(Level.NETHER);
        // мир прошлого прогона остаётся на диске: место каждый раз новое, иначе чанк прочтётся, а не создастся
        int x = 3000 + h.getLevel().random.nextInt(60_000) * 16, z = 3000 + h.getLevel().random.nextInt(60_000) * 16;
        h.assertTrue(!ready(nether, x, z), "chunk must be new");
        long[] t = {0, 0, 0}; // прошлый тик, самый долгий, сколько тиков
        long start = System.nanoTime();
        TravelApi.Result r = go(p, nether, x, 64, z);
        long call = System.nanoTime() - start;
        boolean waited = ready(nether, x, z);
        java.util.function.Consumer<ServerTickEvent.Pre> tick = e -> {
            long now = System.nanoTime();
            if (t[0] != 0) t[1] = Math.max(t[1], now - t[0]);
            t[0] = now;
            t[2]++;
        };
        NeoForge.EVENT_BUS.addListener(tick);
        h.succeedWhen(() -> {
            boolean arrived = p.level() == nether;
            h.assertTrue(arrived, "not there yet");
            NeoForge.EVENT_BUS.unregister(tick);
            RYSMap.LOG.info("[travel] call {} ms, arrived after {} ms, {} ticks, longest tick {} ms, call waited for the chunk: {}",
                call / 1_000_000, (System.nanoTime() - start) / 1_000_000, t[2], t[1] / 1_000_000, waited);
            leave(p);
            if (!r.ok() || waited) throw new IllegalStateException("teleport held the main thread for " + call / 1_000_000 + " ms");
        });
    }

    /** Обычный мир: игрок прибывает, когда чанки готовы, и очередь пуста. */
    @GameTest(template = "empty", timeoutTicks = 2_000_000, batch = "travel_far")
    public static void arrivesWhenReady(GameTestHelper h) {
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        ServerLevel level = h.getLevel();
        h.assertTrue(go(p, level, 9000, -60, 9000).ok(), "teleport starts");
        h.assertTrue(p.getX() < 8000, "not moved before the chunks are ready");
        h.succeedWhen(() -> {
            h.assertTrue(Math.abs(p.getX() - 9000.5) < 8 && Math.abs(p.getZ() - 9000.5) < 8, "not there yet");
            leave(p);
            try {
                if (waiting() != 0) throw new IllegalStateException("still waiting: " + waiting());
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /** Спящий сначала просыпается и только потом переносится: иначе «Покинуть кровать» вернёт его к кровати. */
    @GameTest(template = "empty", batch = "travel_bed")
    public static void sleeperWakesUp(GameTestHelper h) {
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        BlockPos bed = h.absolutePos(new BlockPos(1, 1, 1));
        p.startSleeping(bed);
        h.assertTrue(p.isSleeping(), "sleeps");
        double x = bed.getX() + 40.5, y = bed.getY() + 5, z = bed.getZ() + 0.5;
        TravelApi.Result r = TravelApi.get().teleport(p, TravelApi.Trip.to(TravelApi.Spot.of(h.getLevel(), x, y, z)).reason(TravelApi.Reason.STAFF)
            .skipCooldown().skipWarmup().skipClaims().skipSafeSpot().build());
        boolean awake = !p.isSleeping(), there = p.position().distanceToSqr(x, y, z) < 1;
        leave(p);
        h.assertTrue(r.ok() && awake && there, "awake " + awake + ", there " + there);
        h.succeed();
    }

    /** Игрок вышел, пока чанк создаётся: загрузка снята. */
    @GameTest(template = "empty", timeoutTicks = 2_000_000, batch = "travel_leave")
    public static void leavingCancels(GameTestHelper h) throws ReflectiveOperationException {
        ServerPlayer p = h.makeMockServerPlayerInLevel();
        h.assertTrue(go(p, p.server.getLevel(Level.NETHER), -6000, 64, 6000).ok(), "teleport starts");
        h.assertTrue(waiting() == 1, "waits");
        leave(p);
        h.runAfterDelay(2, () -> {
            try {
                h.assertTrue(waiting() == 0, "released");
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
            h.succeed();
        });
    }
}
