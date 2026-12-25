package works.repka.rysmap.server;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import works.repka.ryscore.player.PlayerMoves;
import works.repka.ryscore.team.TeamsApi;
import works.repka.rysmap.places.GoneTeam;
import works.repka.rysmap.places.PlaceBook;

/**
 * Перенос игрока на новый UUID (ядро 1.34, {@code /rys player move}): дома, история «Назад», авторство мест сервера и дома
 * команды. Всё складывается, поэтому конфликта не бывает ({@link PlaceBook#movePlayer}). Точки карты лежат у самого игрока
 * на его компьютере и от UUID не зависят.
 */
final class PlacesMove implements PlayerMoves.Provider {
    @Override
    public String modId() {
        return "rysmap";
    }

    @Override
    public Component name() {
        return Component.translatableWithFallback("rysmap.move.name", "Places");
    }

    @Override
    public int order() {
        return 40;
    }

    @Override
    public PlayerMoves.Findings preview(PlayerMoves.Context c) {
        PlaceBook book = PlaceStore.get(c.server()).book();
        int homes = book.homes(c.from()).size(), back = book.back(c.from()).size(), places = book.placesBy(c.from());
        PlayerMoves.Findings out = PlayerMoves.Findings.nothing();
        if (homes > 0) out.andFound(homes(homes));
        if (back > 0) out.andFound(back(back));
        if (places > 0) out.andFound(Component.translatableWithFallback("rysmap.move.places", "server places: %s", places));
        // к этому шагу при переносе команда уже у нового, при показе ещё у старого
        if (teamHome(c.server(), c.from(), c.from()) != null || teamHome(c.server(), c.to(), c.from()) != null) {
            out.andFound(Component.translatableWithFallback("rysmap.move.team_home", "team home"));
        }
        goneHome = goneHome(c);
        if (goneHome != null) out.andFound(Component.translatableWithFallback("rysmap.move.gone_home", "home of team %s", goneHome.name()));
        int ownHomes = book.homes(c.to()).size(), ownBack = book.back(c.to()).size();
        if (ownHomes > 0) out.kept(homes(ownHomes));
        if (ownBack > 0) out.kept(back(ownBack));
        return out;
    }

    @Override
    public PlayerMoves.Report move(PlayerMoves.Context c) {
        PlaceStore store = PlaceStore.get(c.server());
        // ник неизвестен: ядро подставило начало UUID, прежний понятнее
        String name = c.to().toString().startsWith(c.toName()) ? "" : c.toName();
        UUID team = teamHome(c.server(), c.to(), c.from());
        if (team == null) team = teamHome(c.server(), c.from(), c.from());
        store.book().movePlayer(c.from(), c.to(), name, MapServer.rules().places.backSize);
        store.touch();
        if (team != null) {
            CompoundTag t = TeamsApi.get().getData(team, Places.TEAM_HOME).copy();
            t.putUUID("by", c.to());
            if (!name.isEmpty()) t.putString("byName", name);
            TeamsApi.get().putData(team, Places.TEAM_HOME, t);
        }
        GoneHome g = goneHome;
        goneHome = null;
        // новый уже в чужой команде, значит прежняя ушла в архив
        if (g != null && g.to().equals(c.to()) && TeamsApi.get().teamOf(c.to()).equals(g.into())) TeamsApi.get().putData(g.into(), Places.TEAM_HOME, g.home());
        PlacesServer.changedAll(c.server());
        return null; // найденное при показе переехало целиком
    }

    /**
     * Дом прежней команды нового из него одного: при замене она уходит в архив раньше карты (порядок 10), поэтому дом
     * снимается при показе, который ядро зовёт прямо перед переносом. Достаётся команде переезжающего, если у неё дома нет.
     */
    private record GoneHome(UUID to, UUID into, Component name, CompoundTag home) {}

    private @org.jetbrains.annotations.Nullable GoneHome goneHome;

    private static @org.jetbrains.annotations.Nullable GoneHome goneHome(PlayerMoves.Context c) {
        TeamsApi teams = TeamsApi.get();
        UUID own = teams.teamOf(c.to());
        GoneTeam g = GoneTeam.of(c.replace(), c.from(), teams.teamOf(c.from()), c.to(), own, teams.members(own).size());
        if (g == null || Places.teamHome(c.server(), g.team()) == null || Places.teamHome(c.server(), g.into()) != null) return null;
        return new GoneHome(c.to(), g.into(), teams.name(g.team()), teams.getData(g.team(), Places.TEAM_HOME).copy());
    }

    /** Команда игрока, если дом команды поставил {@code by}. */
    private static @org.jetbrains.annotations.Nullable UUID teamHome(MinecraftServer server, UUID player, UUID by) {
        UUID team = TeamsApi.get().teamOf(player);
        PlaceBook.Place h = Places.teamHome(server, team);
        return h != null && by.equals(h.by) ? team : null;
    }

    private static Component homes(int n) {
        return Component.translatableWithFallback("rysmap.move.homes", "homes: %s", n);
    }

    private static Component back(int n) {
        return Component.translatableWithFallback("rysmap.move.back", "\"Back\" entries: %s", n);
    }
}
