package works.repka.rysmap.client;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import works.repka.ryscore.map.MapApi;
import works.repka.ryscore.ui.Icons;
import works.repka.rysmap.net.MapNet;

/**
 * Слои меток модов с сервера (0.2.20, {@code ryscore.map.ServerMarkers}): на каждый слой сервера свой слой карты, метки
 * приходят пакетом {@link MapNet.ServerMarks} целиком и заменяют прежние. Слой, однажды заведённый в эту игру, остаётся
 * в реестре ядра и после выхода пустым. Только главный поток.
 */
public final class ServerMarksLayer implements MapApi.Layer {
    private static final Map<ResourceLocation, MapNet.MarkLayer> INFO = new HashMap<>();
    private static final Map<ResourceLocation, List<MapNet.Mark>> MARKS = new HashMap<>();
    private static final Set<ResourceLocation> REGISTERED = new HashSet<>();
    private static long revision;

    private final ResourceLocation id;

    private ServerMarksLayer(ResourceLocation id) {
        this.id = id;
    }

    public static void accept(MapNet.ServerMarks p) {
        INFO.clear();
        MARKS.clear();
        for (MapNet.MarkLayer l : p.layers()) INFO.put(l.id(), l);
        for (MapNet.Mark m : p.marks()) MARKS.computeIfAbsent(m.layer(), k -> new ArrayList<>()).add(m);
        revision++;
        for (ResourceLocation l : INFO.keySet()) if (REGISTERED.add(l)) MapApi.get().layer(new ServerMarksLayer(l));
        for (ResourceLocation l : MARKS.keySet()) if (REGISTERED.add(l)) MapApi.get().layer(new ServerMarksLayer(l));
    }

    public static void clear() {
        INFO.clear();
        MARKS.clear();
        revision++;
    }

    /** Сколько меток пришло с сервера, для автотеста. */
    public static int count() {
        int n = 0;
        for (List<MapNet.Mark> l : MARKS.values()) n += l.size();
        return n;
    }

    /** Значок по имени {@code Icons.Shape}; неизвестное или пустое имя: {@code fallback}. */
    static Icons.Shape shape(@Nullable String name, Icons.Shape fallback) {
        if (name == null || name.isBlank()) return fallback;
        try {
            return Icons.Shape.valueOf(name.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return fallback;
        }
    }

    private @Nullable MapNet.MarkLayer info() {
        return INFO.get(id);
    }

    @Override public ResourceLocation id() { return id; }

    @Override
    public Component name() {
        MapNet.MarkLayer l = info();
        return l != null ? l.name() : Component.literal(id.getPath());
    }

    @Override
    public Icons.Shape icon() {
        MapNet.MarkLayer l = info();
        return shape(l != null ? l.icon() : null, Icons.Shape.TARGET);
    }

    @Override
    public int order() {
        MapNet.MarkLayer l = info();
        return l != null ? l.order() : 50;
    }

    @Override
    public boolean onByDefault() {
        MapNet.MarkLayer l = info();
        return l == null || l.onByDefault();
    }

    @Override
    public long revision() {
        return revision;
    }

    private static MapApi.Target target(ResourceKey<Level> dimension, MapNet.Mark m) {
        return MapApi.Target.builder(dimension, m.x(), m.y(), m.z()).label(m.label()).build();
    }

    @Override
    public Collection<MapApi.Marker> markers(ResourceKey<Level> dimension) {
        List<MapNet.Mark> marks = MARKS.get(id);
        if (marks == null) return List.of();
        String dim = dimension.location().toString();
        Icons.Shape layerIcon = icon();
        List<MapApi.Marker> out = new ArrayList<>();
        for (MapNet.Mark m : marks) {
            if (!m.dimension().equals(dim)) continue;
            out.add(MapApi.Marker.builder(m.id()).pos(dimension, m.x(), m.y(), m.z())
                .kind(m.alert() ? MapApi.Kind.ALERT : MapApi.Kind.POINT)
                .icon(shape(m.icon(), layerIcon)).item(m.item()).color(m.color())
                .label(m.label()).note(m.note()).radius(m.radius()).minimap(m.minimap())
                .click(() -> MapApi.get().track(target(dimension, m)))
                .build());
        }
        return out;
    }

    @Override
    public List<MapApi.Hit> search(String query) {
        List<MapNet.Mark> marks = MARKS.get(id);
        if (marks == null || query.isBlank()) return List.of();
        String q = query.toLowerCase(Locale.ROOT);
        List<MapApi.Hit> out = new ArrayList<>();
        for (MapNet.Mark m : marks) {
            if (!m.label().getString().toLowerCase(Locale.ROOT).contains(q)) continue;
            ResourceLocation dim = ResourceLocation.tryParse(m.dimension());
            if (dim == null) continue;
            out.add(MapApi.Hit.builder(m.label(), target(ResourceKey.create(Registries.DIMENSION, dim), m)).icon(shape(m.icon(), icon())).build());
        }
        return out;
    }
}
