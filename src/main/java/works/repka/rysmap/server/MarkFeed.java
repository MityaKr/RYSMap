package works.repka.rysmap.server;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.jetbrains.annotations.Nullable;
import works.repka.ryscore.map.ServerMarkers;
import works.repka.ryscore.team.TeamsApi;
import works.repka.rysmap.net.MapNet;

/**
 * Метки модов с сервера (0.2.20, задача 8.5 «Двигателя Разрушения»): моды пишут в реестр ядра {@link ServerMarkers},
 * карта раз в секунду смотрит, что видит каждый игрок, и шлёт пакет {@link MapNet.ServerMarks}, только когда набор
 * изменился. У мода, который ставит метки, своей сети нет.
 */
public final class MarkFeed {
    /** Что ушло игроку в прошлый раз: слои и метки (сравнение по ссылке, метки ядра неизменяемы). */
    private record Sent(List<ServerMarkers.Layer> layers, List<ServerMarkers.Marker> marks) {
        static final Sent EMPTY = new Sent(List.of(), List.of());
    }

    private static final Map<UUID, Sent> LAST = new HashMap<>();
    private static final Map<UUID, Long> LAST_REV = new HashMap<>();
    private static final Map<UUID, UUID> LAST_TEAM = new HashMap<>();

    private MarkFeed() {}

    static void clear() {
        LAST.clear();
        LAST_REV.clear();
        LAST_TEAM.clear();
    }

    /** Игрок вошёл: у клиента меток нет, первый непустой набор уходит целиком. */
    static void forget(UUID player) {
        LAST.remove(player);
        LAST_REV.remove(player);
        LAST_TEAM.remove(player);
    }

    /** Команда игрока для {@link ServerMarkers.Audience}: без RYSTeams и вне команды сам игрок. */
    static UUID teamOf(@Nullable TeamsApi teams, UUID player) {
        try {
            UUID t = teams == null ? null : teams.teamOf(player);
            return t == null ? player : t;
        } catch (Throwable e) {
            return player;
        }
    }

    /** Чистая часть без классов игры: модульные тесты идут без Minecraft. */
    static final class Diff {
        private Diff() {}

        /** Нужно ли слать: набор не совпал с прошлым (сравнение по ссылке, метки ядра неизменяемы). */
        static boolean due(@Nullable List<?> lastLayers, @Nullable List<?> lastMarks, List<?> layers, List<?> marks) {
            return !sameRefs(lastLayers == null ? List.of() : lastLayers, layers) || !sameRefs(lastMarks == null ? List.of() : lastMarks, marks);
        }

        static boolean sameRefs(List<?> a, List<?> b) {
            if (a.size() != b.size()) return false;
            for (int i = 0; i < a.size(); i++) if (a.get(i) != b.get(i)) return false;
            return true;
        }
    }

    /** Слои, которые нужны набору меток: зарегистрированные и те, у которых есть метки. */
    static List<ServerMarkers.Layer> layersFor(List<ServerMarkers.Layer> registered, List<ServerMarkers.Marker> marks) {
        List<ServerMarkers.Layer> out = new ArrayList<>(registered);
        Set<Object> have = new HashSet<>();
        for (ServerMarkers.Layer l : registered) have.add(l.id());
        for (ServerMarkers.Marker m : marks) {
            if (have.add(m.layer())) out.add(ServerMarkers.Layer.builder(m.layer()).build());
        }
        return out;
    }

    static MapNet.ServerMarks packet(List<ServerMarkers.Layer> layers, List<ServerMarkers.Marker> marks) {
        List<MapNet.MarkLayer> ls = new ArrayList<>(layers.size());
        for (ServerMarkers.Layer l : layers) ls.add(new MapNet.MarkLayer(l.id(), l.name(), l.icon(), l.order(), l.onByDefault()));
        List<MapNet.Mark> ms = new ArrayList<>(marks.size());
        for (ServerMarkers.Marker m : marks) {
            ms.add(new MapNet.Mark(m.layer(), m.id(), m.dimension().location().toString(), m.x(), m.y(), m.z(), m.label(), m.note(),
                m.color(), m.icon(), m.item(), m.radius(), m.alert(), m.minimap()));
        }
        return new MapNet.ServerMarks(ls, ms);
    }

    static void send(MinecraftServer server) {
        List<ServerPlayer> all = server.getPlayerList().getPlayers();
        if (LAST.size() > all.size()) {
            Set<UUID> online = new HashSet<>();
            for (ServerPlayer p : all) online.add(p.getUUID());
            LAST.keySet().retainAll(online);
            LAST_REV.keySet().retainAll(online);
            LAST_TEAM.keySet().retainAll(online);
        }
        long rev = ServerMarkers.revision();
        TeamsApi teams = TeamsApi.get();
        List<ServerMarkers.Layer> registered = null;
        for (ServerPlayer p : all) {
            if (!p.connection.hasChannel(MapNet.ServerMarks.TYPE)) continue;
            UUID id = p.getUUID();
            UUID team = teamOf(teams, id);
            Long lastRev = LAST_REV.get(id);
            if (lastRev != null && lastRev == rev && Objects.equals(LAST_TEAM.get(id), team)) continue;
            LAST_REV.put(id, rev);
            LAST_TEAM.put(id, team);
            if (registered == null) registered = ServerMarkers.layers();
            List<ServerMarkers.Marker> marks = ServerMarkers.visibleTo(id, team);
            Sent last = LAST.getOrDefault(id, Sent.EMPTY);
            // слоёв без меток не шлём, пока у игрока не было ни одной метки: клиенту без них показывать нечего
            List<ServerMarkers.Layer> layers = marks.isEmpty() && last.marks().isEmpty() ? List.of() : layersFor(registered, marks);
            if (!Diff.due(last.layers(), last.marks(), layers, marks)) continue;
            LAST.put(id, new Sent(layers, marks));
            MapNet.send(p, packet(layers, marks));
        }
    }
}
