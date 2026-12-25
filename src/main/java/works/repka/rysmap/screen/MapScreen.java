package works.repka.rysmap.screen;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import works.repka.ryscore.map.MapApi;
import works.repka.ryscore.theme.Theme;
import works.repka.ryscore.theme.ThemeManager;
import works.repka.ryscore.ui.Draw;
import works.repka.ryscore.ui.Icons;
import works.repka.ryscore.ui.KeyedScreen;
import works.repka.ryscore.ui.Kit;
import works.repka.ryscore.ui.Scroller;
import works.repka.ryscore.ui.Type.Weight;
import works.repka.rysmap.client.ClientEntry;
import works.repka.rysmap.client.MapSession;
import works.repka.rysmap.hud.Minimap;
import works.repka.rysmap.layer.Layers;
import works.repka.rysmap.point.PointStore;
import works.repka.rysmap.point.PointsLayer;

/**
 * Окно карты (макет {@code 10}, урезано по плану 13.2). Шапка 28: плитка, имя мира, вкладка «Карта», шестерёнка
 * настроек, крестик. Сайдбар 122 (0.2.12): «Слои» плиткой значков с числом меток, ниже всё место под «Точки» по
 * группам «Мои» и «Гибель» с расстоянием, внизу «Точка здесь». Полотно: тайлы, области слоёв с обводкой групп, метки
 * с подписями; слева сверху «Обзор | режимы», список измерения, «Поверхность | Пещеры» и этаж ({@link WorldBar});
 * справа сверху справка и масштаб, слева снизу «Ко мне · Пробел» и координаты с биомом под курсором,
 * справа снизу линейка. Тянется мышью, колесо приближает к курсору, правая кнопка открывает меню (пункты модов из
 * {@link MapApi#menus()} и «Скопировать координаты»). Окно открывается сразу: недостающие тайлы приходят следом.
 */
public final class MapScreen extends KeyedScreen {
    static final int W = 600, H = 364, HEADER = 28, SIDEBAR = 122;
    /** Единиц холста на блок: от дальнего плана до крупного. */
    private static final double MIN_ZOOM = 0.125, MAX_ZOOM = 8;
    private static final int MENU_W = 128, ROW = 14, TOOL = 15;
    private static final int[] SCALE_STEPS = {10, 20, 50, 100, 200, 500, 1000, 2000, 5000, 10000};

    private final Kit.Hits hits = new Kit.Hits();
    private final Kit.Dropdown dimDrop = new Kit.Dropdown();
    private final Scroller listScroll = new Scroller();
    ResourceKey<Level> dimension;
    double centerX, centerZ, zoom = 1;
    private boolean dragging, dragged;
    int wx, wy, ww, wh, cx0, cy0, cw, ch;
    private works.repka.ryscore.ui.@Nullable ContextMenu menu;
    private final List<String> dimensions = new ArrayList<>();
    private int listTop, listBottom;
    private @Nullable List<String> tip;
    /** Выбранная точка: панель справа и пунктир от игрока. */
    private java.util.@Nullable UUID selected;
    private @Nullable PointEditor editor;
    private Kit.@Nullable Dialog dialog;
    /** Открыта страница настроек вместо полотна (шестерёнка в шапке). */
    private @Nullable SettingsPage settings;


    /** Чужая вкладка окна ({@link MapApi#tab}) вместо карты или null. */
    private MapApi.@Nullable Tab tab;
    /** Режим полотна ({@link MapApi#mode}) и его вид, пока он включён; null: «Обзор». */
    private MapApi.@Nullable Mode mode;
    private MapApi.@Nullable ModeView modeView;
    private final CanvasSurface surface = new CanvasSurface();
    private boolean modeMouse;
    /** Длинный список точек (макет 25): раскрыт на всю высоту, порядок, свёрнутые группы, выбранные Shift+кликом. */
    private boolean listExpanded;
    private int listSort;
    private final java.util.Set<String> collapsed = new java.util.HashSet<>();
    private final java.util.Set<java.util.UUID> multi = new java.util.LinkedHashSet<>();
    /** «Поверхность | Пещеры» (М5) и этаж, который листается Ctrl+колесом. */
    boolean caves;
    int floor;
    /** Чужая метка с панелью ({@link MapApi.Marker#panel()}), открытая кликом. */
    private MapApi.@Nullable Marker panelMarker;
    /** Поиск в шапке (макет 14) и его место в прошлом кадре. */
    private final MapSearch search = new MapSearch();
    private int searchX, searchY;
    /** Клавиша / поставила курсор в поиск: её символ в поле не пишется. */
    private boolean skipSlash;

    /** Мышь в прошлом кадре, единицы окна: клавиша T телепортирует под курсор. */
    private int lastMx = -1, lastMy = -1;
    static final ResourceLocation TELEPORT_ITEM = ResourceLocation.fromNamespaceAndPath("rysmap", "teleport");
    static final ResourceLocation PING_ITEM = ResourceLocation.fromNamespaceAndPath("rysmap", "ping");
    /** Игрок под курсором в прошлом кадре: клик ведёт к нему путь (Т2). */
    private works.repka.rysmap.hud.Entities.@Nullable Dot lastHoverDot;
    /** Подсказка кучи мобов под курсором в этом кадре (отзыв автора 19.11) или null. */
    private @Nullable List<String> hoverPile;

    private MapScreen(ResourceKey<Level> dimension, double x, double z) {
        super(Component.translatable("rysmap.screen.title"));
        // правило семьи: база 480×270, когда 640×400 не помещается при 100 % (макеты 80–87)
        useCompactBase();
        this.dimension = dimension;
        this.centerX = x;
        this.centerZ = z;
    }

    /** Открыть на игроке; под землёй сразу на этаже игрока. */
    public static void open() {
        LocalPlayer p = Minecraft.getInstance().player;
        MapSession session = ClientEntry.session();
        if (p == null || session == null) return;
        MapScreen s = new MapScreen(p.level().dimension(), p.getX(), p.getZ());
        Integer cave = session.caveFloor();
        s.floor = works.repka.rysmap.scan.Floors.of(p.getBlockY());
        s.caves = cave != null;
        Minecraft.getInstance().setScreen(s);
    }

    /** Открыть на цели ({@link MapApi#open}). */
    public static void open(MapApi.Target target) {
        if (ClientEntry.session() == null) return;
        MapScreen s = new MapScreen(target.dimension(), target.x(), target.z());
        s.zoom = 2;
        Minecraft.getInstance().setScreen(s);
    }

    @Override
    protected void init() {
        super.init();
        ww = Math.min(W, width - 16);
        wh = Math.min(H, height - 16);
        wx = (width - ww) / 2;
        wy = (height - wh) / 2;
        int side = compact() ? RAIL : SIDEBAR;
        cx0 = wx + side;
        cy0 = wy + HEADER;
        cw = ww - side;
        ch = wh - HEADER;
        if (editor != null) for (works.repka.ryscore.ui.Field f : editor.fields()) addWidget(f);
        scanDimensions();
        works.repka.rysmap.client.PlacesLayer.editor(this::editPlace);
    }

    private void scanDimensions() {
        dimensions.clear();
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null) dimensions.add(p.level().dimension().location().toString());
        MapSession s = ClientEntry.session();
        if (s == null) return;
        Path root = s.store.root();
        if (!Files.isDirectory(root)) return;
        try (Stream<Path> walk = Files.walk(root, 4)) {
            walk.filter(f -> f.getFileName().toString().equals("palette.json")).forEach(f -> {
                Path rel = root.relativize(f.getParent());
                if (rel.getNameCount() < 2) return;
                StringBuilder id = new StringBuilder(rel.getName(0).toString()).append(':');
                for (int i = 1; i < rel.getNameCount(); i++) id.append(i > 1 ? "/" : "").append(rel.getName(i));
                if (!dimensions.contains(id.toString())) dimensions.add(id.toString());
            });
        } catch (IOException ignored) {
            // список измерений не главное: текущее уже есть
        }
    }

    // ---- рисование ----

    @Override
    protected void draw(GuiGraphics g, int mx, int my, float partial) {
        lastMx = mx;
        lastMy = my;
        hits.clear();
        tip = null;
        Theme t = ThemeManager.get();
        Theme canvas = slate();
        g.fill(0, 0, width, height, t.c("overlay"));
        t.panel(g, wx, wy, ww, wh);
        MapSession s = ClientEntry.session();
        if (s == null) return;

        if (settings != null) {
            header(g, t, s, mx, my);
            settings.draw(g, t, hits, this, mx, my);
            search.drawResults(g, t, hits, this, searchX, searchY, mx, my);
            if (tip != null && !search.focused()) Kit.tooltip(g, t, tip, mx, my);
            return;
        }
        if (tab != null && !safeAvailable(tab)) setTab(null);
        if (tab != null) {
            MapApi.Tab current = tab;
            try {
                current.render(g, t, wx, wy + HEADER, ww, wh - HEADER, compact(), hits, mx, my);
            } catch (Throwable e) {
                works.repka.rysmap.RYSMap.LOG.error("[rysmap] tab {} crashed", current.id(), e);
                tab = null;
            }
            header(g, t, s, mx, my);
            search.drawResults(g, t, hits, this, searchX, searchY, mx, my);
            if (tip != null && !search.focused()) Kit.tooltip(g, t, tip, mx, my);
            return;
        }
        canvas(g, t, canvas, s, mx, my, partial);
        PointStore.Point sel = selectedPoint();
        MapApi.Panel foreign = sel == null ? markerPanel() : null;
        if (foreign != null) MarkerPanel.draw(g, t, hits, this, panelMarker, foreign, mx, my);
        if (sel != null) {
            @SuppressWarnings("unchecked") List<String>[] panelTip = new List[1];
            PointPanel.draw(g, t, hits, this, sel, mx, my, panelTip);
            if (panelTip[0] != null) tip = panelTip[0];
        }
        sidebar(g, t, s, mx, my);
        header(g, t, s, mx, my);
        if (editor != null) editor.draw(g, t, hits, this, mx, my);

        if (dimDrop.open) {
            List<Kit.Option> options = new ArrayList<>();
            int selected = 0;
            for (int i = 0; i < dimensions.size(); i++) {
                options.add(new Kit.Option(dimensionName(dimensions.get(i))));
                if (dimensions.get(i).equals(dimension.location().toString())) selected = i;
            }
            Kit.dropdownList(g, t, hits, dimDrop, options, selected, 140, mx, my, i -> switchTo(dimensions.get(i)));
        }
        if (menu != null) menu(g, t, mx, my);
        else if (tip != null && !dimDrop.open && dialog == null && (editor == null || !editor.over(mx, my))) Kit.tooltip(g, t, tip, mx, my);
        if (dialog != null) Kit.dialog(g, t, hits, dialog, mx, my);
        else search.drawResults(g, t, hits, this, searchX, searchY, mx, my);
    }

    private void header(GuiGraphics g, Theme t, MapSession s, int mx, int my) {
        int y = wy;
        Draw.round(g, wx + 8, y + 7, 14, 14, 4, 0xFF4F8F6A);
        Icons.draw(g, Icons.Shape.COMPASS, wx + 11, y + 10, 8, 0xFFFFFFFF);
        String world = MapSession.title(minecraft, s.store.key());
        float bx = wx + 8 + 14 + 4.5f;
        // сжатая раскладка: имя мира спрятано (макет 80)
        String shown = compact() ? "" : Draw.ellipsize(world, 110, 15, Weight.SEMIBOLD);
        Draw.label(g, shown, bx, y + HEADER / 2f, 15, Weight.SEMIBOLD, t.c("text.primary"));
        // имени нет: остаётся вкладка «Карта», второй раз то же слово не пишем
        int tx = (int) (bx + (shown.isEmpty() ? 0 : Draw.labelWidth(shown, 15, Weight.SEMIBOLD) + 9));
        tx += Kit.sectionTab(g, t, hits, tx, y, HEADER, Component.translatable("rysmap.screen.tab.map").getString(), settings == null && tab == null, mx, my, () -> {
            closeSettings();
            setTab(null);
        });
        for (MapApi.Tab other : MapApi.tabs()) {
            if (!safeAvailable(other)) continue;
            tx += Kit.sectionTab(g, t, hits, tx, y, HEADER, other.name().getString(), settings == null && tab == other, mx, my, () -> {
                closeSettings();
                setTab(other);
            });
        }
        int closeX = wx + ww - 7 - 18;
        Kit.close(g, t, hits, closeX, y + 5, mx, my, this::onClose);
        int gearX = closeX - 4 - 18;
        boolean hot = Kit.over(mx, my, gearX, y + 5, 18, 18);
        boolean on = settings != null;
        if (t.beveled()) {
            if (on) t.pressed(g, gearX, y + 5, 18, 18, 0);
            else t.button(g, gearX, y + 5, 18, 18, hot, false);
        } else {
            Draw.roundBox(g, gearX, y + 5, 18, 18, 4.5f, hot ? Draw.mix(t.c("button.bg"), t.c("text.primary"), 0.08f) : t.c("button.bg"),
                on ? t.c("text.secondary") : t.c("button.border"));
        }
        Icons.draw(g, Icons.Shape.GEAR, gearX + 4.5f, y + 9.5f, 9, hot || on ? t.c("text.primary") : t.c("button.fg"));
        searchX = gearX - 6 - MapSearch.W;
        searchY = y + 5;
        if (searchX > tx + 8) search.drawField(g, t, hits, this, searchX, searchY, mx, my);
        hits.add(gearX, y + 5, 18, 18, b -> {
            if (settings == null) openSettings();
            else closeSettings();
        });
        if (hot) tip = List.of(Component.translatable("rysmap.screen.settings").getString());
        Kit.divider(g, t, wx, wy + HEADER - 0.5f, ww);
    }

    void openSettings() {
        closeEditor();
        menu = null;
        dimDrop.close();
        settings = new SettingsPage();
    }

    void closeSettings() {
        settings = null;
    }

    /** Для автотеста: строка в поиске; возвращает заголовок первого результата или пусто. */
    public String searchForTest(String q) {
        search.focus(true);
        search.field.setValue(q);
        List<MapSearch.Result> r = search.compute(q, this);
        return r.isEmpty() ? "" : r.get(0).title();
    }

    /** Для автотеста: страница настроек. */
    /** Открытая чужая вкладка окна или пусто (проверки: «Земля» RYSClaims это вкладка {@code rysclaims:land}). */
    public String tabForTest() {
        return tab == null ? "" : tab.id().toString();
    }

    public void settingsForTest() {
        openSettings();
    }

    /** Для автотеста: вкладка страницы настроек (minimap, world, server, places, keys). */
    public void settingsTabForTest(String id) {
        if (settings != null) settings.tab(id);
    }

    /** Для автотеста: прокрутить страницу настроек. */
    public void settingsScrollForTest(float value) {
        if (settings != null) settings.scrollTo(value);
    }

    private void sidebar(GuiGraphics g, Theme t, MapSession s, int mx, int my) {
        int top = wy + HEADER, bottom = wy + wh;
        if (compact() && !railOpen) {
            rail(g, t, top, bottom, mx, my);
            return;
        }
        if (compact()) {
            // раскрытая рейка ложится поверх полотна; клик мимо закрывает её
            g.pose().pushPose();
            g.pose().translate(0, 0, 200);
            hits.add(wx, top, SIDEBAR, bottom - top, b -> {});
        }
        float r = t.beveled() ? 0 : t.r("panel.radius");
        if (t.beveled()) {
            t.sidebar(g, wx, top, SIDEBAR, bottom - top);
        } else {
            // левый нижний угол повторяет скругление окна
            Draw.rect(g, wx + 1, top, SIDEBAR - 1, (int) (bottom - top - r - 1), t.c("sidebar.bg"));
            Draw.round(g, wx + 1, bottom - 2 * r - 1, SIDEBAR - 1, 2 * r, r - 1, t.c("sidebar.bg"));
            Draw.rect(g, wx + SIDEBAR - (int) r, (int) (bottom - 2 * r - 1), (int) r, (int) (2 * r), t.c("sidebar.bg"));
            Draw.rect(g, wx + SIDEBAR - 1, top, 1, bottom - top - 1, t.c("panel.border"));
        }
        int x0 = wx + 4, rw = SIDEBAR - 8;
        int y = top + 2;

        // слои плиткой значков (0.2.12): «Мир» переехал на полотно, место отдано точкам
        List<MapApi.Layer> layers = MapApi.layers();
        if (!layers.isEmpty() && !listExpanded) {
            Kit.caps(g, t, Component.translatable("rysmap.screen.layers").getString(), wx + 9, y + 6 + 3.25f, 11, 0.44f);
            y += 17;
            y = layerTiles(g, t, layers, wx + 7, SIDEBAR - 14, y, mx, my) + 5;
        }

        // точки
        int footer = bottom - 24;
        // заголовок «Точки»: клик раскрывает список на всю высоту; справа порядок
        String ptitle = Component.translatable("rysmap.screen.points").getString();
        boolean hotTitle = Kit.over(mx, my, wx + 4, y + 2, 60, 12);
        Kit.capsColored(g, ptitle, wx + 9, y + 6 + 3.25f, 11, 0.44f, hotTitle ? t.c("text.primary") : t.c("text.dim"));
        Icons.draw(g, listExpanded ? Icons.Shape.DOWN : Icons.Shape.UP, wx + 9 + Draw.labelWidth(ptitle.toUpperCase(java.util.Locale.ROOT), 11, Weight.MEDIUM) + ptitle.length() * 0.44f + 3, y + 6, 6, t.c("text.dim"));
        hits.add(wx + 4, y + 2, 60, 12, b -> listExpanded = !listExpanded);
        if (hotTitle) tip = List.of(Component.translatable(listExpanded ? "rysmap.list.collapse" : "rysmap.list.expand").getString());
        String sortName = Component.translatable("rysmap.list.sort." + listSort).getString();
        float sw = Draw.labelWidth(sortName, 11, Weight.REGULAR);
        boolean hotSort = Kit.over(mx, my, (int) (wx + SIDEBAR - 9 - sw - 2), y + 2, (int) sw + 4, 12);
        Draw.label(g, sortName, wx + SIDEBAR - 9 - sw, y + 6 + 3.25f, 11, Weight.REGULAR, hotSort ? t.c("text.primary") : t.c("link"));
        hits.add((int) (wx + SIDEBAR - 9 - sw - 2), y + 2, (int) sw + 4, 12, b -> listSort = (listSort + 1) % 3);
        y += 15;
        listTop = y;
        listBottom = footer - 1;
        String dim = dimension.location().toString();
        LocalPlayer player = Minecraft.getInstance().player;
        // список точек сортируется по ревизии точек, измерению, порядку и (для «ближе») клетке игрока 8×8,
        // а не каждый кадр (разбор логики 19.11, п. 9)
        long cell = player == null ? 0 : ((long) (player.getBlockX() >> 3) << 32) ^ (player.getBlockZ() >> 3);
        java.util.List<Object> listKey = java.util.List.of(s.points().revision(), s.points().hashCode(), dim, listSort, listSort == 0 ? cell : 0L);
        if (!listKey.equals(pointListKey)) {
            List<PointStore.Point> m = new ArrayList<>(), dd = new ArrayList<>();
            for (PointStore.Point p : s.points().points()) {
                if (!p.dimension.equals(dim)) continue;
                (p.death() ? dd : m).add(p);
            }
            Comparator<PointStore.Point> near = Comparator.comparingDouble(p -> distance(player, p));
            m.sort(switch (listSort) {
                case 1 -> Comparator.comparing((PointStore.Point p) -> PointsLayer.name(p).toLowerCase(java.util.Locale.ROOT));
                case 2 -> Comparator.comparingLong((PointStore.Point p) -> p.created).reversed();
                default -> near;
            });
            dd.sort(Comparator.comparingLong((PointStore.Point p) -> p.created).reversed());
            pointListMine = m;
            pointListDeaths = dd;
            pointListKey = listKey;
        }
        List<PointStore.Point> mine = pointListMine, deaths = pointListDeaths;
        List<Object> placeRows = placeRows();
        int content = placeRowsHeight(placeRows);
        if (!mine.isEmpty()) content += 10 + mine.size() * ROW;
        if (!deaths.isEmpty()) content += 10 + deaths.size() * ROW;
        if (content == 0) content = 12;
        float scroll = listScroll.update(Math.max(0, content - (listBottom - listTop)));
        Draw.scissor(g, wx, listTop, wx + SIDEBAR - 1, listBottom);
        hits.clip(listTop, listBottom);
        float ly = listTop - scroll;
        ly = drawPlaces(g, t, placeRows, x0, rw, ly, player, mx, my);
        // выше уже стоят дома, места или «Назад»: список не пустой, сказать нечего
        if (mine.isEmpty() && deaths.isEmpty() && placeRows.isEmpty()) {
            Draw.label(g, Component.translatable("rysmap.screen.points.empty").getString(), x0 + 4, ly + 6, 11, Weight.REGULAR, t.c("text.dim"));
        }
        ly = group(g, t, Component.translatable("rysmap.screen.points.mine").getString(), mine, x0, rw, ly, player, mx, my);
        group(g, t, Component.translatable("rysmap.screen.points.deaths").getString(), deaths, x0, rw, ly, player, mx, my);
        hits.unclip();
        g.disableScissor();

        // низ: «Точка здесь»
        Draw.rect(g, wx + 1, footer, SIDEBAR - 2, 1, t.c("panel.border"));
        multi.removeIf(id -> s.points().find(id) == null);
        if (!multi.isEmpty()) {
            int half = (SIDEBAR - 12 - 3) / 2;
            String hide = Component.translatable("rysmap.list.hide", multi.size()).getString();
            String del = Component.translatable("rysmap.list.delete", multi.size()).getString();
            toolButton(g, t, wx + 6, footer + 5, half, 14, Icons.Shape.EYE, hide, null, true, mx, my, this::hideMulti);
            toolButton(g, t, wx + 6 + half + 3, footer + 5, SIDEBAR - 12 - half - 3, 14, null, del, null, true, mx, my, this::askDeleteMulti);
        } else {
            String label = Component.translatable("rysmap.screen.point_here").getString();
            toolButton(g, t, wx + 6, footer + 5, SIDEBAR - 12, 14, Icons.Shape.PLUS, label, keyName(ClientEntry.NEW_POINT), true, mx, my, this::pointHere);
        }
        if (compact()) g.pose().popPose();
    }

    private @Nullable Object pointListKey;
    private List<PointStore.Point> pointListMine = List.of(), pointListDeaths = List.of();

    private float group(GuiGraphics g, Theme t, String title, List<PointStore.Point> points, int x0, int rw, float y, @Nullable LocalPlayer player, int mx, int my) {
        if (points.isEmpty()) return y;
        boolean folded = collapsed.contains(title);
        int ty = Math.round(y);
        boolean hotGroup = Kit.over(mx, my, x0, ty, rw, 10) && my >= listTop && my < listBottom;
        Icons.draw(g, folded ? Icons.Shape.CHEVRON_RIGHT : Icons.Shape.CHEVRON_DOWN, x0 + 1, y + 2.5f, 6, t.c("text.dim"));
        Draw.label(g, title, x0 + 8, y + 3.5f + 2.75f, 11, Weight.REGULAR, hotGroup ? t.c("text.primary") : t.c("text.dim"));
        String n = Integer.toString(points.size());
        Draw.label(g, n, x0 + rw - 4 - Draw.labelWidth(n, 11, Weight.REGULAR), y + 6.25f, 11, Weight.REGULAR, t.c("text.dim"));
        hits.add(x0, ty, rw, 10, b -> {
            if (!collapsed.remove(title)) collapsed.add(title);
        });
        y += 10;
        if (folded) return y;
        for (PointStore.Point p : points) {
            int iy = Math.round(y);
            boolean hot = Kit.over(mx, my, x0, iy, rw, ROW) && my >= listTop && my < listBottom;
            boolean sel = isSelected(p) || multi.contains(p.id);
            if (sel) Draw.round(g, x0, y, rw, ROW, 3.5f, t.c("tab.active.bg"));
            else if (hot) Draw.round(g, x0, y, rw, ROW, 3.5f, t.c("button.bg"));
            Draw.disc(g, x0 + 8.5f, y + ROW / 2f, 4.5f, PointsLayer.color(p));
            Icons.draw(g, PointsLayer.icon(p.icon), x0 + 6f, y + ROW / 2f - 2.5f, 5, 0xFF15181F);
            String d = player != null && player.level().dimension().location().toString().equals(p.dimension) ? Words.distance(distance(player, p)) : "";
            float dw = Draw.labelWidth(d, 11, Weight.REGULAR);
            Draw.label(g, Draw.ellipsize(PointsLayer.name(p), rw - 22 - dw, 12.5f, Weight.REGULAR), x0 + 17, y + ROW / 2f, 12.5f, Weight.REGULAR,
                sel || hot ? t.c("text.primary") : t.c("text.secondary"));
            if (!d.isEmpty()) Draw.label(g, d, x0 + rw - 4 - dw, y + ROW / 2f, 11, Weight.REGULAR, t.c("text.muted"));
            hits.add(x0, iy, rw, ROW, b -> {
                // Shift+клик выбирает несколько; обычный клик снимает выбор и открывает панель
                if (hasShiftDown()) {
                    if (!multi.remove(p.id)) multi.add(p.id);
                    selected = null;
                } else {
                    multi.clear();
                    selectPoint(p, true);
                }
            });
            y += ROW;
        }
        return y;
    }

    private static double distance(@Nullable LocalPlayer player, PointStore.Point p) {
        if (player == null) return 0;
        double dx = player.getX() - (p.x + 0.5), dz = player.getZ() - (p.z + 0.5);
        return Math.sqrt(dx * dx + dz * dz);
    }

    /**
     * Плитка слоёв (0.2.12): значок-переключатель на слой, включённый на плашке и яркий, выключенный без плашки и
     * тусклый; число меток бейджем в правом верхнем углу. Имя, число и что делает клик в подсказке. Клик включает и
     * выключает, ПКМ открывает настройки слоя, если они есть. Чужие слои реестра встают в ту же сетку, лишние уходят
     * новой строкой. Возвращает низ сетки.
     */
    private int layerTiles(GuiGraphics g, Theme t, List<MapApi.Layer> layers, int x, int width, int top, int mx, int my) {
        LayerGrid.Grid grid = LayerGrid.of(layers.size(), x, width);
        boolean placesTab = works.repka.rysmap.client.PlacesClient.data().present && works.repka.rysmap.client.PlacesClient.data().op;
        int hover = grid.at(mx, my, top);
        for (int i = 0; i < layers.size(); i++) {
            MapApi.Layer layer = layers.get(i);
            int tx = grid.x(i), ty = grid.y(i, top), s = grid.tile();
            boolean on = Layers.visible(layer), hot = i == hover;
            if (t.beveled()) {
                if (on) t.pressed(g, tx, ty, s, s, 0);
                else t.button(g, tx, ty, s, s, hot, false);
            } else {
                float r = Math.min(t.r("button.radius"), 4.5f);
                if (on) Draw.round(g, tx, ty, s, s, r, hot ? Draw.mix(t.c("filter.active.bg"), t.c("text.primary"), 0.08f) : t.c("filter.active.bg"));
                else if (hot) Draw.round(g, tx, ty, s, s, r, t.c("slot.hover"));
                Draw.roundBorder(g, tx, ty, s, s, r, on ? t.c("button.border") : Draw.alpha(t.c("panel.border"), 0.7f));
            }
            int fg = hot ? t.c("text.primary") : on ? t.c("text.secondary") : t.c("text.dim");
            float ix = tx + (s - 8) / 2f, iy = ty + (s - 8) / 2f;
            Icons.draw(g, layer.icon(), ix, iy, 8, fg);
            // выключенный перечёркнут, как прежний глаз: состояние читается не только цветом (в vanilla плашки похожи)
            if (!on) Draw.line(g, ix - 0.5f, iy + 8.5f, ix + 8.5f, iy - 0.5f, 0.9f, fg);
        }
        // бейджи отдельным проходом: угол бейджа заходит на соседний промежуток и не должен прятаться под плиткой
        for (int i = 0; i < layers.size(); i++) {
            MapApi.Layer layer = layers.get(i);
            int count = layerCount(layer);
            if (count <= 0) continue;
            boolean on = Layers.visible(layer);
            String text = count < 1000 ? Integer.toString(count) : works.repka.ryscore.ui.Numbers.compact(count);
            float tw = Draw.labelWidth(text, 9.5f, Weight.SEMIBOLD);
            float bh = 6.5f, bw = Math.max(bh, tw + 3);
            float bx = grid.x(i) + grid.tile() - bw + 2.5f, by = grid.y(i, top) - 2.5f;
            if (t.beveled()) Draw.rect(g, (int) bx, (int) by, (int) Math.ceil(bw), (int) Math.ceil(bh), t.c("button.bg"));
            else Draw.roundBox(g, bx, by, bw, bh, bh / 2f, t.c("sidebar.bg"), on ? t.c("button.border") : t.c("panel.border"));
            Draw.label(g, text, bx + (bw - tw) / 2f, by + bh / 2f, 9.5f, Weight.SEMIBOLD, on ? t.c("text.secondary") : t.c("text.dim"));
        }
        for (int i = 0; i < layers.size(); i++) {
            MapApi.Layer layer = layers.get(i);
            boolean on = Layers.visible(layer);
            String tab = LayerGrid.settingsTab(layer.id().getNamespace(), layer.id().getPath(), placesTab);
            hits.add(grid.x(i), grid.y(i, top), grid.tile(), grid.tile(), b -> {
                if (b == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
                    if (tab != null) {
                        openSettings();
                        if (settings != null) settings.tab(tab);
                    }
                } else if (b == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                    Layers.setVisible(layer, !on);
                }
            });
            if (i == hover) {
                int count = layerCount(layer);
                List<String> lines = new ArrayList<>();
                lines.add(layer.name().getString() + (count > 0 ? " · " + works.repka.rysmap.hud.Minimap.group(count) : ""));
                lines.add(Component.translatable(on ? "rysmap.layers.tip.hide" : "rysmap.layers.tip.show").getString());
                if (tab != null) lines.add(Component.translatable("rysmap.layers.tip.settings").getString());
                tip = lines;
            }
        }
        return top + grid.height();
    }

    /** Число меток слоя в показанном измерении (у игроков и мобов по этажу). */
    private int layerCount(MapApi.Layer layer) {
        return layer instanceof works.repka.rysmap.hud.Entities.Layer el ? el.count(dimension, caves ? floor : null) : Layers.markers(layer, dimension).size();
    }

    /** Кнопка-инструмент (макет {@code .tb}, {@code .btn.sm}): значок, подпись, клавиша в рамке. */
    int toolButton(GuiGraphics g, Theme t, int x, int y, int w, int h, @Nullable Icons.Shape icon, String label, @Nullable String key,
                   boolean sidebarBg, int mx, int my, Runnable action) {
        float iconW = icon == null ? 0 : 7 + 3;
        float keyW = key == null ? 0 : Draw.labelWidth(key, 11, Weight.REGULAR) + 5 + 3;
        float textW = Draw.labelWidth(label, 12, Weight.MEDIUM);
        if (w <= 0) w = (int) Math.ceil(5 + iconW + textW + keyW + 5);
        boolean hot = Kit.over(mx, my, x, y, w, h);
        if (t.beveled()) {
            t.button(g, x, y, w, h, hot, false);
        } else {
            int fill = sidebarBg ? t.c("button.bg") : t.c("sidebar.bg");
            if (hot) fill = Draw.mix(fill, t.c("text.primary"), 0.08f);
            Draw.roundBox(g, x, y, w, h, Math.min(t.r("button.radius"), h / 2f), fill, t.c("button.border"));
        }
        float cx = x + (w - (iconW + textW + keyW)) / 2f;
        int fg = hot ? t.c("text.primary") : t.c("text.secondary");
        if (icon != null) {
            Icons.draw(g, icon, cx, y + (h - 7) / 2f, 7, fg);
            cx += iconW;
        }
        Draw.label(g, label, cx, y + h / 2f, 12, Weight.MEDIUM, fg);
        cx += textW + 3;
        if (key != null) kbd(g, t, key, cx, y + h / 2f);
        hits.add(x, y, w, h, b -> {
            if (b == 0) action.run();
        });
        return w;
    }

    /** Клавиша в рамке (макет {@code .kbd}): кегль 11, высота 8. */
    static float kbd(GuiGraphics g, Theme t, String key, float x, float cy) {
        float w = Draw.labelWidth(key, 11, Weight.REGULAR) + 5;
        if (t.beveled()) Draw.rect(g, (int) x, (int) (cy - 4), (int) w, 8, t.c("button.bg"));
        else Draw.roundBox(g, x, cy - 4, w, 8, 2.5f, t.c("button.bg"), t.c("button.border"));
        Draw.label(g, key, x + 2.5f, cy, 11, Weight.REGULAR, t.c("text.muted"));
        return w;
    }

    static @Nullable String keyName(net.minecraft.client.KeyMapping key) {
        if (key.isUnbound()) return null;
        return key.getTranslatedKeyMessage().getString();
    }

    private void canvas(GuiGraphics g, Theme t, Theme canvas, MapSession s, int mx, int my, float partial) {
        float r = t.beveled() ? 0 : t.r("panel.radius");
        Draw.rect(g, cx0, cy0, cw - (int) r, ch - 1, canvas.c("map.bg"));
        Draw.round(g, cx0 + cw - 2 * r - 1, cy0, 2 * r, ch - 1, r - 1, canvas.c("map.bg"));
        String dim = tileId();
        s.viewFloor(caves && playerHere() ? floor : null);
        // дальний план (М6): мельче 0,5 единицы на блок рисуются уменьшенные тайлы и сетка регионов
        boolean far = zoom < FAR_ZOOM;
        works.repka.rysmap.tile.TileTextures layer = far ? s.overview : s.tiles;
        layer.brightness(caves ? 1f : MapSession.nightBrightness(Minecraft.getInstance().level, partial));
        layer.draw(g, dim, centerX, centerZ, zoom, cx0, cy0, cw, ch, clips(r));
        layer.brightness(1f);
        if (far) regionGrid(g, canvas);
        // подсветка биомов (М7, макет 20): карта приглушена, подходящие места цветом подсветки
        MapApi.Highlight hl = caves ? null : s.syncHighlight();
        if (hl != null) {
            Draw.rect(g, cx0, cy0, cw - (int) r, ch - 1, 0x8C101216);
            s.highlight.draw(g, dim, centerX, centerZ, zoom, cx0, cy0, cw, ch, clips(r));
        }
        MapApi.ModeView view = modeView;
        if (view != null && safe(view::dimTiles, false)) Draw.rect(g, cx0, cy0, cw - (int) r, ch - 1, 0x99101216);
        if (view == null || safe(view::drawAreas, true)) areas(g);
        if (view != null) {
            try {
                view.render(g, canvas, surface, mx, my);
            } catch (Throwable e) {
                works.repka.rysmap.RYSMap.LOG.error("[rysmap] mode {} crashed", mode == null ? "?" : mode.id(), e);
                setMode(null);
            }
        }
        selectionLine(g, partial);
        MapApi.Marker hover = markers(g, canvas, mx, my);
        hoverPile = null;
        works.repka.rysmap.hud.Entities.Dot hoverDot = hover == null ? entities(g, canvas, mx, my, partial) : null;
        lastHoverDot = hoverDot;
        player(g, partial);
        barBoxes.clear();
        worldBar(g, t, modes(g, t, mx, my), mx, my);
        highlightChip(g, t, mx, my);
        keysHint(g, t, mx, my);
        tools(g, t, mx, my);
        modePanel(g, t, mx, my);
        message(g, t, mx, my);

        boolean overCanvas = Kit.over(mx, my, cx0, cy0, cw, ch) && menu == null && !dimDrop.open && !overTools(mx, my);
        if (hover != null && overCanvas) {
            List<String> lines = new ArrayList<>();
            lines.add(hover.label().getString());
            if (hover.note() != null) lines.add(hover.note().getString());
            if (hover.tooltip() != null) {
                try {
                    for (Component c : hover.tooltip().get()) lines.add(c.getString());
                } catch (Throwable ignored) {
                    // подсказка чужого слоя упала: показываем то, что есть
                }
            }
            tip = lines;
        } else if (hoverDot == null && hoverPile != null && overCanvas) {
            tip = hoverPile;
        } else if (hoverDot != null && overCanvas) {
            List<String> lines = new ArrayList<>();
            lines.add(hoverDot.label());
            LocalPlayer me = Minecraft.getInstance().player;
            if (me != null && me.level().dimension().equals(dimension)) {
                double dx = hoverDot.x() - me.getX(), dz = hoverDot.z() - me.getZ();
                lines.add(Words.fromHere(dx, dz));
            }
            if (hoverDot.kind() == works.repka.rysmap.hud.Entities.Kind.TEAM) lines.add(Component.translatable("rysmap.entity.team").getString());
            if (hoverDot.player()) lines.add(Component.translatable("rysmap.entity.track").getString());
            tip = lines;
        } else if (overCanvas && !dragging && modeTooltip(mx, my) != null) {
            tip = modeTooltip(mx, my);
        } else if (overCanvas && !dragging) {
            int chx = Math.floorDiv((int) Math.floor(blockX(mx)), 16), chz = Math.floorDiv((int) Math.floor(blockZ(my)), 16);
            List<Component> chunkTip = Layers.tooltip(dimension, chx, chz);
            if (!chunkTip.isEmpty()) {
                List<String> lines = new ArrayList<>();
                for (Component c : chunkTip) lines.add(c.getString());
                tip = lines;
            }
        }
    }

    /** Полосы обрезки тайлов: правый нижний угол полотна повторяет скругление окна. */
    private float[] clips(float r) {
        float x0 = cx0, y0 = cy0, x1 = cx0 + cw - 1, y1 = cy0 + ch - 1;
        if (r <= 0.5f) return new float[]{x0, y0, x1, y1};
        int rows = (int) Math.ceil(r);
        float[] out = new float[(rows + 1) * 4];
        int n = 0;
        out[n++] = x0; out[n++] = y0; out[n++] = x1; out[n++] = y1 - rows;
        for (int i = 0; i < rows; i++) {
            float dy = i + 0.5f;
            float inset = r - (float) Math.sqrt(Math.max(0, r * r - dy * dy));
            out[n++] = x0; out[n++] = y1 - i - 1; out[n++] = x1 - inset; out[n++] = y1 - i;
        }
        return out;
    }

    /** Правый край видимого полотна: открытая панель точки закрывает его часть. */
    int visibleRight() {
        MapApi.PanelView pv = modeView == null ? null : safe(modeView::panel, null);
        if (pv != null) return cx0 + cw - pv.width();
        return cx0 + cw - (selectedPoint() != null || markerPanel() != null ? PointPanel.W : 0);
    }

    /** Уведомлениям полотно под кнопками до открытой панели точки (ядро 1.33), в настройках и на чужой вкладке полоса внизу. */
    @Override
    protected int @Nullable [] noticeArea() {
        if (settings != null) return NoticeRoom.settings(wx, wy, ww, wh);
        if (tab != null) return NoticeRoom.tab(wx, wy, ww, wh);
        int edge = TOOL + 10, w = visibleRight() - cx0 - 12, h = ch - edge * 2;
        return w <= 0 || h <= 0 ? null : new int[] {cx0 + 6, cy0 + edge, w, h};
    }

    private boolean overTools(int mx, int my) {
        int right = visibleRight();
        for (int[] b : barBoxes) if (Kit.over(mx, my, b[0], b[1], b[2], b[3])) return true;
        return Kit.over(mx, my, right - 6 - TOOL * 3 - 6, cy0 + 6, TOOL * 3 + 6, TOOL)
            || Kit.over(mx, my, cx0 + 6, cy0 + ch - 6 - TOOL, 170, TOOL)
            || Kit.over(mx, my, right - 6 - 110, cy0 + ch - 6 - TOOL, 110, TOOL)
            || mx >= right;
    }

    private void tools(GuiGraphics g, Theme t, int mx, int my) {
        // справа сверху: справка, минус, плюс
        int right = visibleRight();
        int y = cy0 + 6, x = right - 6 - TOOL;
        square(g, t, x, y, Icons.Shape.PLUS, mx, my, () -> zoomAt(cx0 + cw / 2.0, cy0 + ch / 2.0, 1));
        x -= TOOL + 3;
        square(g, t, x, y, Icons.Shape.MINUS, mx, my, () -> zoomAt(cx0 + cw / 2.0, cy0 + ch / 2.0, -1));
        x -= TOOL + 3;
        boolean hot = square(g, t, x, y, null, mx, my, () -> {});
        Draw.info(g, x + 3.5f, y + 3.5f, 8, hot ? t.c("text.primary") : t.c("text.secondary"));
        // в режиме мышь занята выделением чанков, карту двигает средняя кнопка (режим пока один, «Занять» RYSClaims)
        if (hot) tip = List.of(Component.translatable(mode == null ? "rysmap.screen.help" : "rysmap.screen.help.mode").getString());

        // слева снизу: «Ко мне · Пробел», координаты и биом под курсором
        int by = cy0 + ch - 6 - TOOL;
        int bw = toolButton(g, t, cx0 + 6, by, 0, TOOL, Icons.Shape.TARGET, Component.translatable("rysmap.screen.to_me").getString(),
            Component.translatable("rysmap.screen.key.space").getString(), false, mx, my, this::toPlayer);
        // справа снизу: линейка; координаты под курсором не заходят на неё (при открытой панели биом прячется первым)
        int blocks = SCALE_STEPS[0];
        for (int step : SCALE_STEPS) if (step * zoom <= 100) blocks = step;
        float bar = (float) (blocks * zoom);
        String label = Words.plural(blocks, "rysmap.screen.blocks");
        float lw = Draw.labelWidth(label, 11.5f, Weight.REGULAR);
        float w = 5 + bar + 4 + lw + 5;
        float sx = right - 6 - w;
        boolean overCanvas = Kit.over(mx, my, cx0, cy0, right - cx0, ch);
        int px = cx0 + 6 + bw + 3;
        if (overCanvas) {
            int bx = (int) Math.floor(blockX(mx)), bz = (int) Math.floor(blockZ(my));
            String biome = biome(bx, bz);
            // то же место в парном мире: Верхний мир делится на 8, Нижний умножается (портал в пару)
            int[] o = works.repka.rysmap.point.Portal.toOther(dimension.location().toString(), bx, bz);
            boolean inNether = dimension.location().toString().equals(works.repka.rysmap.point.Portal.NETHER);
            String other = o == null ? "" : Component.translatable(inNether ? "rysmap.screen.in_overworld" : "rysmap.screen.in_nether",
                works.repka.rysmap.hud.Minimap.group(o[0]), works.repka.rysmap.hud.Minimap.group(o[1])).getString();
            float base = 5 + coordWidth("X", bx) + 5 + coordWidth("Z", bz) + 5;
            float ow = other.isEmpty() ? 0 : 5 + Draw.labelWidth(other, 11.5f, Weight.REGULAR) + 5;
            float cwid = base + ow + (biome.isEmpty() ? 0 : 5 + Draw.labelWidth(biome, 12, Weight.REGULAR) + 5);
            if (px + cwid > sx - 4) {
                biome = "";
                cwid = base + ow;
            }
            if (px + cwid > sx - 4) {
                other = "";
                cwid = base;
            }
            if (px + cwid <= right - 6) {
                pill(g, t, px, by, cwid, TOOL);
                float cx = px + 5;
                cx = coord(g, t, "X", bx, cx, by + TOOL / 2f) + 5;
                cx = coord(g, t, "Z", bz, cx, by + TOOL / 2f) + 5;
                if (!other.isEmpty()) {
                    Draw.rect(g, (int) cx, by + 3, 1, TOOL - 6, t.c("panel.border"));
                    Draw.label(g, other, cx + 5, by + TOOL / 2f, 11.5f, Weight.REGULAR, t.c("text.muted"));
                    cx += ow;
                }
                if (!biome.isEmpty()) {
                    Draw.rect(g, (int) cx, by + 3, 1, TOOL - 6, t.c("panel.border"));
                    Draw.label(g, biome, cx + 5, by + TOOL / 2f, 12, Weight.REGULAR, t.c("text.muted"));
                }
                if (px + cwid > sx - 4) return;
            }
        }
        if (sx < px) return;
        pill(g, t, sx, by, w, TOOL);
        int lc = t.c("text.secondary");
        float ly = by + TOOL / 2f + 1.5f;
        Draw.rect(g, (int) (sx + 5), (int) ly, (int) bar, 1, lc);
        Draw.rect(g, (int) (sx + 5), (int) ly - 3, 1, 3, lc);
        Draw.rect(g, (int) (sx + 5 + bar) - 1, (int) ly - 3, 1, 3, lc);
        Draw.label(g, label, sx + 5 + bar + 4, by + TOOL / 2f, 11.5f, Weight.REGULAR, t.c("text.muted"));
    }

    private boolean square(GuiGraphics g, Theme t, int x, int y, @Nullable Icons.Shape icon, int mx, int my, Runnable action) {
        boolean hot = Kit.over(mx, my, x, y, TOOL, TOOL);
        if (t.beveled()) {
            t.button(g, x, y, TOOL, TOOL, hot, false);
        } else {
            int fill = t.c("sidebar.bg");
            if (hot) fill = Draw.mix(fill, t.c("text.primary"), 0.08f);
            Draw.roundBox(g, x, y, TOOL, TOOL, Math.min(t.r("button.radius"), TOOL / 2f), fill, t.c("button.border"));
        }
        if (icon != null) Icons.draw(g, icon, x + 3.5f, y + 3.5f, 8, hot ? t.c("text.primary") : t.c("text.secondary"));
        hits.add(x, y, TOOL, TOOL, b -> {
            if (b == 0) action.run();
        });
        return hot;
    }

    private static void pill(GuiGraphics g, Theme t, float x, float y, float w, float h) {
        if (t.beveled()) Draw.bevel(g, x, y, w, h, t.c("sidebar.bg"), t.c("panel.bevel.dark"), t.c("panel.bevel.light"), 1, false);
        else Draw.roundBox(g, x, y, w, h, Math.min(t.r("button.radius"), h / 2f), t.c("sidebar.bg"), t.c("panel.border"));
    }

    private static float coordWidth(String axis, int v) {
        return Draw.labelWidth(axis, 10.5f, Weight.SEMIBOLD) + 2 + Draw.labelWidth(Minimap.group(v), 12, Weight.REGULAR);
    }

    private static float coord(GuiGraphics g, Theme t, String axis, int v, float x, float cy) {
        Draw.label(g, axis, x, cy, 10.5f, Weight.SEMIBOLD, t.c("text.dim"));
        float ax = x + Draw.labelWidth(axis, 10.5f, Weight.SEMIBOLD) + 2;
        String s = Minimap.group(v);
        Draw.label(g, s, ax, cy, 12, Weight.REGULAR, t.c("text.secondary"));
        return ax + Draw.labelWidth(s, 12, Weight.REGULAR);
    }

    /** Биом под курсором: только в прогруженных чанках своего измерения (клиент знает биомы только там). */
    private String biome(int x, int z) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null || !mc.level.dimension().equals(dimension)) return "";
        if (!mc.level.getChunkSource().hasChunk(x >> 4, z >> 4)) return "";
        var holder = mc.level.getBiome(new BlockPos(x, mc.player == null ? 64 : mc.player.getBlockY(), z));
        return holder.unwrapKey().map(k -> Component.translatable("biome." + k.location().getNamespace() + "." + k.location().getPath()).getString()).orElse("");
    }

    public static String dimensionName(String id) {
        String key = "rysmap.dimension." + id.replace(':', '.').replace('/', '.');
        Component c = Component.translatable(key);
        String s = c.getString();
        return s.equals(key) ? id : s;
    }

    private void areas(GuiGraphics g) {
        double halfW = cw / 2.0 / zoom, halfH = ch / 2.0 / zoom;
        int chx0 = (int) Math.floor((centerX - halfW) / 16), chx1 = (int) Math.floor((centerX + halfW) / 16);
        int chz0 = (int) Math.floor((centerZ - halfH) / 16), chz1 = (int) Math.floor((centerZ + halfH) / 16);
        if ((long) (chx1 - chx0) * (chz1 - chz0) > 64 * 64 * 16) return; // слишком далеко: области не рисуются
        double ox = cx0 + cw / 2.0 - centerX * zoom, oz = cy0 + ch / 2.0 - centerZ * zoom;
        for (MapApi.Layer layer : Layers.shown()) {
            if (layer.areas() == null) continue;
            Layers.drawAreas(g, layer, dimension, chx0 - 1, chz0 - 1, chx1 + 1, chz1 + 1, ox, oz, zoom, cx0, cy0, cx0 + cw - 1, cy0 + ch - 1);
        }
    }

    boolean isSelected(PointStore.Point p) {
        return p.id.equals(selected);
    }

    /** Выбранная точка или null (её удалили или выбора нет). */
    @Nullable
    PointStore.Point selectedPoint() {
        MapSession s = ClientEntry.session();
        if (selected == null || s == null) return null;
        PointStore.Point p = s.points().find(selected);
        if (p == null) selected = null;
        return p;
    }

    void select(java.util.@Nullable UUID id) {
        selected = id;
    }

    /** Выбор точки из списка или с полотна: панель справа; из списка карта встаёт на точку левее панели. */
    void selectPoint(PointStore.Point p, boolean center) {
        selected = p.id;
        if (center) {
            switchTo(p.dimension);
            centerX = p.x + 0.5 + PointPanel.W / 2.0 / zoom;
            centerZ = p.z + 0.5;
        }
    }

    /** Пунктир от игрока к выбранной точке (макет {@code 15}). */
    private void selectionLine(GuiGraphics g, float partial) {
        PointStore.Point p = selectedPoint();
        LocalPlayer pl = Minecraft.getInstance().player;
        if (p == null || pl == null || !p.dimension.equals(dimension.location().toString()) || !pl.level().dimension().equals(dimension)) return;
        float x0 = sx(net.minecraft.util.Mth.lerp(partial, pl.xo, pl.getX())), y0 = sy(net.minecraft.util.Mth.lerp(partial, pl.zo, pl.getZ())), x1 = sx(p.x + 0.5), y1 = sy(p.z + 0.5);
        float[] c = clipLine(x0, y0, x1, y1, cx0, cy0, visibleRight(), cy0 + ch);
        if (c != null) Draw.dashed(g, c[0], c[1], c[2], c[3], 1f, 3, 2.5f, 0xE6F7F8FB);
    }

    /** Отрезок, обрезанный прямоугольником (Лианг и Барски), или null. */
    private static float @Nullable [] clipLine(float x0, float y0, float x1, float y1, float minX, float minY, float maxX, float maxY) {
        float t0 = 0, t1 = 1, dx = x1 - x0, dy = y1 - y0;
        float[] p = {-dx, dx, -dy, dy}, q = {x0 - minX, maxX - x0, y0 - minY, maxY - y0};
        for (int i = 0; i < 4; i++) {
            if (p[i] == 0) {
                if (q[i] < 0) return null;
                continue;
            }
            float r = q[i] / p[i];
            if (p[i] < 0) t0 = Math.max(t0, r);
            else t1 = Math.min(t1, r);
            if (t0 > t1) return null;
        }
        return new float[]{x0 + t0 * dx, y0 + t0 * dy, x0 + t1 * dx, y0 + t1 * dy};
    }

    // ---- окна точки ----

    /** Окно новой точки у места {@code spot}, рядом с экранной точкой {@code ax, ay}. */
    void openEditor(MapApi.Spot spot, int ax, int ay) {
        MapSession s = ClientEntry.session();
        if (s == null) return;
        int n = s.points().points().size() + 1;
        setEditor(new PointEditor(null, spot.dimension().location().toString(), spot.x(), spot.y(), spot.z(),
            Component.translatable("rysmap.point.numbered", n).getString(), n % PointStore.COLORS, ax, ay));
    }

    void edit(PointStore.Point p) {
        setEditor(new PointEditor(p, p.dimension, p.x, p.y, p.z, p.name, p.color, (int) sx(p.x + 0.5), (int) sy(p.z + 0.5)));
    }

    private void setEditor(PointEditor e) {
        closeEditor();
        editor = e;
        for (works.repka.ryscore.ui.Field f : e.fields()) addWidget(f);
        setFocused(e.name);
    }

    void closeEditor() {
        if (editor != null) for (works.repka.ryscore.ui.Field f : editor.fields()) removeWidget(f);
        editor = null;
        placeEditing = null;
        placeEdited = null;
        setFocused(null);
    }

    void submitEditor() {
        MapSession s = ClientEntry.session();
        if (editor == null || s == null) return;
        if (submitPlace()) return;
        boolean isNew = editor.editing == null;
        PointStore.Point p = editor.result();
        if (p == null) return;
        if (isNew) s.points().add(p);
        else s.points().changed();
        s.savePoints();
        if (MapApi.get() instanceof works.repka.rysmap.api.MapApiImpl api && api.tracking(p.id)) trackOn(p);
        closeEditor();
        selected = p.id;
    }

    void pointsChanged() {
        MapSession s = ClientEntry.session();
        if (s == null) return;
        s.points().changed();
        s.savePoints();
    }

    /** «В путь» и «Снять путь». */
    void track(PointStore.Point p) {
        if (MapApi.get() instanceof works.repka.rysmap.api.MapApiImpl api && api.tracking(p.id)) api.track(null);
        else trackOn(p);
    }

    private static void trackOn(PointStore.Point p) {
        ResourceLocation loc = ResourceLocation.tryParse(p.dimension);
        if (loc == null || !(MapApi.get() instanceof works.repka.rysmap.api.MapApiImpl api)) return;
        api.trackPoint(p.id, MapApi.Target.builder(ResourceKey.create(Registries.DIMENSION, loc), p.x + 0.5, p.y, p.z + 0.5)
            .label(Component.literal(PointsLayer.name(p))).build());
    }

    void askDelete(PointStore.Point p) {
        dialog = new Kit.Dialog(Component.translatable("rysmap.point.delete.title", PointsLayer.name(p)).getString())
            .text(Component.translatable("rysmap.point.delete.text").getString())
            .no(Component.translatable("rysmap.point.cancel").getString(), () -> dialog = null)
            .yes(Component.translatable("rysmap.point.delete").getString(), () -> {
                dialog = null;
                delete(p);
            });
    }

    /** Выбранные Shift+кликом: убрать с миникарты. */
    private void hideMulti() {
        MapSession s = ClientEntry.session();
        if (s == null) return;
        for (java.util.UUID id : multi) {
            PointStore.Point p = s.points().find(id);
            if (p != null) p.minimap = false;
        }
        pointsChanged();
        multi.clear();
    }

    private void askDeleteMulti() {
        int n = multi.size();
        dialog = new Kit.Dialog(Component.translatable("rysmap.list.delete.title", n).getString())
            .text(Component.translatable("rysmap.point.delete.text").getString())
            .no(Component.translatable("rysmap.point.cancel").getString(), () -> dialog = null)
            .yes(Component.translatable("rysmap.point.delete").getString(), () -> {
                dialog = null;
                MapSession s = ClientEntry.session();
                if (s == null) return;
                for (java.util.UUID id : new java.util.ArrayList<>(multi)) {
                    PointStore.Point p = s.points().find(id);
                    if (p != null) delete(p);
                }
                multi.clear();
            });
    }

    /** Для автотеста: длинный список раскрыт и порядок. */
    public void listForTest(boolean expanded, int sort) {
        listExpanded = expanded;
        listSort = sort;
    }

    private void delete(PointStore.Point p) {
        MapSession s = ClientEntry.session();
        if (s == null) return;
        if (MapApi.get() instanceof works.repka.rysmap.api.MapApiImpl api && api.tracking(p.id)) api.track(null);
        s.points().remove(p.id);
        s.savePoints();
        selected = null;
    }

    /** Для автотеста: ответ «Удалить» в окне-вопросе. */
    public void confirmDeleteForTest() {
        PointStore.Point p = selectedPoint();
        dialog = null;
        if (p != null) delete(p);
    }

    /** Для автотеста: выбрать последнее место гибели. */
    public boolean selectDeathForTest() {
        MapSession s = ClientEntry.session();
        if (s == null) return false;
        PointStore.Point last = null;
        for (PointStore.Point p : s.points().points()) if (p.death()) last = p;
        if (last != null) selectPoint(last, true);
        return last != null;
    }

    /** Для автотеста: поле имени окна точки. */
    public void editorNameForTest(String name) {
        if (editor != null) editor.name.setValue(name);
    }

    /** Для автотеста: выбрать первую точку с таким именем, открыть правку или новую точку. */
    public boolean selectForTest(String name) {
        MapSession s = ClientEntry.session();
        if (s == null) return false;
        for (PointStore.Point p : s.points().points()) {
            if (p.name.equals(name)) {
                selectPoint(p, true);
                return true;
            }
        }
        return false;
    }

    public void newPointForTest() {
        int ax = cx0 + cw / 2 + 40, ay = cy0 + ch / 2 - 30;
        int bx = (int) Math.floor(blockX(ax)), bz = (int) Math.floor(blockZ(ay));
        openEditor(new MapApi.Spot(dimension, bx, 70, bz, bx >> 4, bz >> 4), ax, ay);
        if (editor != null) {
            editor.name.setValue("Дубрава");
            editor.icon = "star";
            editor.color = 2;
        }
    }

    public void editForTest() {
        PointStore.Point p = selectedPoint();
        if (p != null) edit(p);
    }

    public void deleteForTest() {
        PointStore.Point p = selectedPoint();
        if (p != null) askDelete(p);
    }


    private @Nullable MapApi.Marker markers(GuiGraphics g, Theme canvas, int mx, int my) {
        MapApi.Marker hover = null;
        // район поиска кругом (цель квеста, макет 19): под метками
        for (MapApi.Layer layer : Layers.shown()) {
            for (MapApi.Marker m : Layers.markers(layer, dimension)) {
                if (m.radius() <= 0) continue;
                float x = sx(m.x()), y = sy(m.z()), rr = (float) (m.radius() * zoom);
                if (rr < 3 || x + rr < cx0 || x - rr > cx0 + cw || y + rr < cy0 || y - rr > cy0 + ch) continue;
                Draw.disc(g, x, y, rr, Draw.alpha(m.color(), 0.14f));
                Draw.ring(g, x, y, rr, 1f, Draw.alpha(m.color(), 0.8f));
            }
        }
        for (MapApi.Layer layer : Layers.shown()) {
            for (MapApi.Marker m : Layers.markers(layer, dimension)) {
                float x = sx(m.x()), y = sy(m.z());
                if (x < cx0 + 5 || x > cx0 + cw - 5 || y < cy0 + 5 || y > cy0 + ch - 5) continue;
                boolean hot = Math.abs(mx - x) <= 6 && Math.abs(my - y) <= 6;
                if (hot) hover = m;
                marker(g, canvas, m, x, y, hot || isSelectedMarker(m));
            }
        }
        return hover;
    }

    /**
     * Игроки и мобы на полотне: голова 10 с подписью имени у игрока, точка у моба. Возвращает сущность под курсором
     * (игрок важнее моба).
     */
    private works.repka.rysmap.hud.Entities.@Nullable Dot entities(GuiGraphics g, Theme canvas, int mx, int my, float partial) {
        int right = visibleRight();
        double x0 = blockX(cx0), x1 = blockX(right), z0 = blockZ(cy0), z1 = blockZ(cy0 + ch);
        works.repka.rysmap.hud.Entities.Dot hover = null;
        float mobSize = (float) Math.max(6, Math.min(10, zoom * 3));
        hoverPile = null;
        List<works.repka.rysmap.hud.Entities.Dot> all = works.repka.rysmap.hud.Entities.collect(dimension, x0, z0, x1, z1, partial, caves ? floor : null);
        // мобы пачкой (головы по типу), потом игроки с подписями
        List<works.repka.rysmap.hud.Entities.Dot> mobs = new ArrayList<>();
        float[] xy = new float[all.size() * 2];
        for (works.repka.rysmap.hud.Entities.Dot d : all) {
            if (d.player()) continue;
            float x = sx(d.x()), y = sy(d.z());
            if (x < cx0 + 5 || x > right - 5 || y < cy0 + 5 || y > cy0 + ch - 5) continue;
            xy[mobs.size() * 2] = x;
            xy[mobs.size() * 2 + 1] = y;
            mobs.add(d);
        }
        // куча под курсором: один моб подсказывает как раньше, куча списком типов
        for (works.repka.rysmap.hud.Entities.Drawn pile : works.repka.rysmap.hud.Entities.mobs(g, mobs, xy, mobSize)) {
            if (!pile.over(mx, my)) continue;
            if (pile.pile().count() == 1) hover = mobs.get(pile.pile().lead());
            else hoverPile = works.repka.rysmap.hud.Entities.pileTip(mobs, pile.pile());
        }
        for (works.repka.rysmap.hud.Entities.Dot d : all) {
            float x = sx(d.x()), y = sy(d.z());
            if (x < cx0 + 5 || x > right - 5 || y < cy0 + 5 || y > cy0 + ch - 5) continue;
            if (d.player()) {
                boolean hot = Math.abs(mx - x) <= 6 && Math.abs(my - y) <= 6;
                if (hot) hover = d;
                works.repka.rysmap.hud.Entities.head(g, d, x, y, 10);
                String label = d.name();
                float lw = Draw.labelWidth(label, 11, Weight.MEDIUM);
                float ly = y + 6 + 1.5f;
                Draw.round(g, x - lw / 2 - 3, ly, lw + 6, 8.5f, 2.5f, canvas.c("map.label.bg"));
                Draw.label(g, label, x - lw / 2, ly + 4.25f, 11, Weight.MEDIUM, canvas.c("map.label.fg"));
            }
        }
        return hover;
    }

    boolean isSelectedMarker(MapApi.Marker m) {
        return m.id().equals(selected);
    }

    /** Метка: круг 11 с тёмной кромкой и значком, под ней подпись на плашке (макет {@code .wp}, {@code .wl}). */
    static void marker(GuiGraphics g, Theme canvas, MapApi.Marker m, float x, float y, boolean selected) {
        if (selected) Draw.disc(g, x, y, 8.5f, 0x38F7F8FB);
        works.repka.rysmap.hud.Entities.pulse(g, m, x, y, 6.25f);
        Draw.disc(g, x, y, 6.25f, selected ? 0xFFF7F8FB : 0xCC0F1116);
        Draw.disc(g, x, y, 5.5f, m.color());
        works.repka.rysmap.hud.Entities.look(g, m, x, y, 7);
        String label = m.label().getString();
        if (label.isEmpty()) return;
        float lw = Draw.labelWidth(label, 11, Weight.MEDIUM);
        float ly = y + 6.25f + 1.5f;
        Draw.round(g, x - lw / 2 - 3, ly, lw + 6, 8.5f, 2.5f, selected ? 0xFFF7F8FB : canvas.c("map.label.bg"));
        Draw.label(g, label, x - lw / 2, ly + 4.25f, 11, selected ? Weight.SEMIBOLD : Weight.MEDIUM, selected ? 0xFF15181F : canvas.c("map.label.fg"));
    }

    private void player(GuiGraphics g, float partial) {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null || !p.level().dimension().equals(dimension)) return;
        float x = sx(net.minecraft.util.Mth.lerp(partial, p.xo, p.getX())), y = sy(net.minecraft.util.Mth.lerp(partial, p.zo, p.getZ()));
        if (x < cx0 || x > cx0 + cw || y < cy0 || y > cy0 + ch) return;
        Draw.disc(g, x, y, 5.5f, 0x90101216);
        Icons.drawRotated(g, Icons.Shape.NAV, x - 6, y - 6, 12, p.getViewYRot(partial) + 180f, 0xFFF7F8FB);
    }

    private void menu(GuiGraphics g, Theme t, int mx, int my) {
        if (menu != null) menu.draw(g, t, hits, mx, my);
    }

    /**
     * Меню ПКМ или меню игрока (макет Essentials 06) общим элементом ядра {@link works.repka.ryscore.ui.ContextMenu}:
     * заголовок «Kot_Boris · Барсуки · 92 м», подсказки справа («запрос»). Пункты одной группы ({@link MapApi#menuGroup})
     * уходят в подменю «Пинг ›» (отзыв автора 19.11); группа из одного видимого пункта остаётся пунктом. Между полосами
     * порядка (метки до 10, дела до 900, инструменты дальше) тонкий разделитель.
     */
    private works.repka.ryscore.ui.ContextMenu buildMenu(int x, int y, MapApi.Spot spot, List<MapApi.MenuItem> items, @Nullable String title,
                                                          java.util.Map<ResourceLocation, String> hints) {
        record Entry(int order, @Nullable MapApi.MenuItem item, @Nullable MapApi.MenuGroup group, List<MapApi.MenuItem> members) {}
        java.util.Map<ResourceLocation, List<MapApi.MenuItem>> grouped = new java.util.LinkedHashMap<>();
        List<Entry> entries = new ArrayList<>();
        for (MapApi.MenuItem item : items) {
            ResourceLocation gid = menuGroupOf(item);
            if (gid != null) grouped.computeIfAbsent(gid, k -> new ArrayList<>()).add(item);
            else entries.add(new Entry(item.order(), item, null, List.of()));
        }
        for (java.util.Map.Entry<ResourceLocation, List<MapApi.MenuItem>> e : grouped.entrySet()) {
            List<MapApi.MenuItem> members = e.getValue();
            members.sort(java.util.Comparator.comparingInt(MapApi.MenuItem::order));
            MapApi.MenuGroup group = MapApi.menuGroup(e.getKey());
            if (members.size() == 1 || group == null) {
                for (MapApi.MenuItem m : members) entries.add(new Entry(m.order(), m, null, List.of()));
                continue;
            }
            int order = group.order() != Integer.MIN_VALUE ? group.order() : members.get(0).order();
            entries.add(new Entry(order, null, group, members));
        }
        entries.sort(java.util.Comparator.comparingInt(Entry::order));
        List<works.repka.ryscore.ui.ContextMenu.Item> rows = new ArrayList<>();
        int band = -1;
        for (Entry e : entries) {
            int b = e.order() < 10 ? 0 : e.order() < 900 ? 1 : 2;
            if (band >= 0 && b != band) rows.add(works.repka.ryscore.ui.ContextMenu.Item.divider());
            band = b;
            if (e.item() != null) {
                rows.add(menuRow(e.item(), spot, hints));
            } else {
                List<works.repka.ryscore.ui.ContextMenu.Item> sub = new ArrayList<>();
                for (MapApi.MenuItem m : e.members()) sub.add(menuRow(m, spot, hints));
                Icons.Shape icon = e.group().icon() != null ? e.group().icon() : e.members().get(0).icon();
                rows.add(works.repka.ryscore.ui.ContextMenu.Item.sub(icon, e.group().label().getString(), sub));
            }
        }
        int menuW = title != null || !hints.isEmpty() ? 150 : MENU_W;
        return new works.repka.ryscore.ui.ContextMenu(x, y, title, rows, menuW);
    }

    /**
     * Группа пункта: своя, если ядро её знает; пинги RYSTeams 0.2.8 и свой пинг карты без группы тоже идут в «Пинг ›»,
     * пока RYSTeams не обновлён.
     */
    static @Nullable ResourceLocation menuGroupOf(MapApi.MenuItem item) {
        ResourceLocation g = item.group();
        if (g != null && MapApi.menuGroup(g) != null) return g;
        ResourceLocation id = item.id();
        if (id.equals(PING_ITEM) || id.getNamespace().equals("rysteams") && id.getPath().startsWith("ping_")) return MapApi.PING_GROUP;
        return null;
    }

    private works.repka.ryscore.ui.ContextMenu.Item menuRow(MapApi.MenuItem item, MapApi.Spot spot, java.util.Map<ResourceLocation, String> hints) {
        boolean enabled;
        try {
            enabled = item.enabled(spot);
        } catch (Throwable e) {
            enabled = false;
        }
        works.repka.ryscore.ui.ContextMenu.Item row = works.repka.ryscore.ui.ContextMenu.Item.of(item.icon(), item.label().getString(), enabled, () -> {
            if (item.id().equals(PointsLayer.POINT_HERE)) {
                // в окне карты «Точка здесь» открывает окно новой точки (макет 16)
                openEditor(spot, (int) sx(spot.x() + 0.5), (int) sy(spot.z() + 0.5));
                return;
            }
            try {
                item.run(spot);
            } catch (Throwable e) {
                works.repka.rysmap.RYSMap.LOG.error("[rysmap] menu item {} crashed", item.id(), e);
            }
        });
        String hint = hints.get(item.id());
        return hint != null && !hint.isEmpty() ? row.hint(hint) : row;
    }

    /** Плашка подсветки сверху полотна: «Подсветка: Равнины» и крестик, который её снимает. */
    private void highlightChip(GuiGraphics g, Theme t, int mx, int my) {
        MapApi.Highlight hl = MapApi.highlighted();
        if (hl == null || caves) return;
        String text = Component.translatable("rysmap.highlight", hl.title()).getString();
        float tw = Draw.labelWidth(text, 12, Weight.MEDIUM);
        int w = (int) Math.ceil(8 + 8 + 4 + tw + 6 + 10 + 4), h = 16;
        // под полосой режимов и «Мира» (0.2.12): сверху полотна она теперь занята
        int x = (int) (cx0 + (visibleRight() - cx0 - w) / 2f), y = Math.max(cy0 + 6, barBottom + 4);
        Draw.roundBox(g, x, y, w, h, 4.5f, Draw.alpha(t.c("panel.bg"), 0.94f), Draw.alpha(hl.color() | 0xFF000000, 0.8f));
        Draw.disc(g, x + 10, y + h / 2f, 3.5f, hl.color() | 0xFF000000);
        Draw.label(g, text, x + 18, y + h / 2f, 12, Weight.MEDIUM, t.c("text.primary"));
        int crossX = x + w - 14;
        boolean hot = Kit.over(mx, my, crossX - 2, y + 2, 12, 12);
        Draw.cross(g, crossX, y + 5, hot ? t.c("text.primary") : t.c("text.muted"));
        hits.add(x, y, w, h, b -> {});
        hits.add(crossX - 2, y + 2, 12, 12, b -> MapApi.get().highlight(null));
    }

    /** Строку клавиш показали в этом окне: при закрытии она запоминается как увиденная. */
    private boolean keysHintShown;

    /**
     * «Назначить» клавиши при первом открытии карты (скептик): у новой точки, «показать все точки», земли клавиш
     * по умолчанию нет, иначе их никто не найдёт. Клик ведёт в настройки управления, крестик прячет.
     */
    private void keysHint(GuiGraphics g, Theme t, int mx, int my) {
        works.repka.rysmap.client.ClientConfig c = works.repka.rysmap.client.ClientConfig.get();
        if (c.keysHintSeen || MapApi.highlighted() != null) return;
        keysHintShown = true;
        String text = Component.translatable("rysmap.keys.hint").getString();
        String link = Component.translatable("rysmap.keys.hint.link").getString();
        float tw = Draw.labelWidth(text, 12, Weight.REGULAR), lw = Draw.labelWidth(link, 12, Weight.MEDIUM);
        int w = (int) Math.ceil(8 + 10 + tw + 5 + lw + 8 + 10 + 4), h = 16;
        int x = (int) (cx0 + (visibleRight() - cx0 - w) / 2f), y = cy0 + ch - 6 - TOOL - 4 - h - 22;
        Draw.roundBox(g, x, y, w, h, 4.5f, Draw.alpha(t.c("panel.bg"), 0.95f), t.c("panel.border"));
        Icons.draw(g, Icons.Shape.KEY, x + 7, y + 4, 8, t.c("text.muted"));
        Draw.label(g, text, x + 18, y + h / 2f, 12, Weight.REGULAR, t.c("text.secondary"));
        float lx = x + 18 + tw + 5;
        boolean hotL = Kit.over(mx, my, (int) lx - 1, y + 2, (int) lw + 2, 12);
        Draw.label(g, link, lx, y + h / 2f, 12, Weight.MEDIUM, hotL ? t.c("text.primary") : t.c("link"));
        hits.add(x, y, w, h, b -> {});
        hits.add((int) lx - 1, y + 2, (int) lw + 2, 12, b -> {
            c.keysHintSeen = true;
            c.save();
            Minecraft.getInstance().setScreen(new net.minecraft.client.gui.screens.options.controls.KeyBindsScreen(this, Minecraft.getInstance().options));
        });
        int crossX = x + w - 14;
        boolean hot = Kit.over(mx, my, crossX - 2, y + 2, 12, 12);
        Draw.cross(g, crossX, y + 5, hot ? t.c("text.primary") : t.c("text.muted"));
        hits.add(crossX - 2, y + 2, 12, 12, b -> {
            c.keysHintSeen = true;
            c.save();
        });
    }

    /** С какого масштаба (единиц на блок) окно переходит на дальний план. */
    static final double FAR_ZOOM = 0.5;

    /** Сетка регионов 512×512 на дальнем плане (макет {@code 12}). */
    private void regionGrid(GuiGraphics g, Theme canvas) {
        int right = cx0 + cw - 1, bottom = cy0 + ch - 1;
        int rx0 = (int) Math.floor(blockX(cx0) / 512), rx1 = (int) Math.ceil(blockX(right) / 512);
        int rz0 = (int) Math.floor(blockZ(cy0) / 512), rz1 = (int) Math.ceil(blockZ(bottom) / 512);
        int n = (rx1 - rx0 + 1) + (rz1 - rz0 + 1);
        if (n > 200) return;
        float[] xy = new float[n * 4];
        int k = 0;
        for (int rx = rx0; rx <= rx1; rx++) {
            float x = sx(rx * 512.0);
            if (x <= cx0 || x >= right) continue;
            xy[k * 4] = x; xy[k * 4 + 1] = cy0; xy[k * 4 + 2] = x; xy[k * 4 + 3] = bottom;
            k++;
        }
        for (int rz = rz0; rz <= rz1; rz++) {
            float y = sy(rz * 512.0);
            if (y <= cy0 || y >= bottom) continue;
            xy[k * 4] = cx0; xy[k * 4 + 1] = y; xy[k * 4 + 2] = right; xy[k * 4 + 3] = y;
            k++;
        }
        if (k > 0) Draw.lines(g, xy, k, 0.5f, Draw.alpha(canvas.c("map.grid") | 0xFF000000, 0.35f));
    }

    // ---- сжатая раскладка (М9) ----

    static final int RAIL = 24;
    /** Рейка раскрыта в полный сайдбар поверх полотна. */
    private boolean railOpen;

    /**
     * Рейка сжатой раскладки (макет {@code 80}): развернуть, мир, слои, точки, игроки; внизу «Точка здесь». Любой значок
     * раскрывает полный сайдбар поверх полотна.
     */
    private void rail(GuiGraphics g, Theme t, int top, int bottom, int mx, int my) {
        float r = t.beveled() ? 0 : t.r("panel.radius");
        if (t.beveled()) t.sidebar(g, wx, top, RAIL, bottom - top);
        else {
            Draw.rect(g, wx + 1, top, RAIL - 1, (int) (bottom - top - r - 1), t.c("sidebar.bg"));
            Draw.round(g, wx + 1, bottom - 2 * r - 1, RAIL - 1, 2 * r, r - 1, t.c("sidebar.bg"));
            Draw.rect(g, wx + RAIL - (int) r, (int) (bottom - 2 * r - 1), (int) r, (int) (2 * r), t.c("sidebar.bg"));
            Draw.rect(g, wx + RAIL - 1, top, 1, bottom - top - 1, t.c("panel.border"));
        }
        // «Мир» живёт на полотне (0.2.12): в рейке его значка нет
        Icons.Shape[] icons = {Icons.Shape.SIDEBAR, Icons.Shape.LAYERS, Icons.Shape.FLAG, Icons.Shape.USERS};
        String[] tips = {"rysmap.rail.open", "rysmap.screen.layers", "rysmap.screen.points", "rysmap.layer.players"};
        int y = top + 6;
        for (int i = 0; i < icons.length; i++) {
            int iy = y + i * 17 + (i > 0 ? 6 : 0);
            boolean hot = Kit.over(mx, my, wx + 3, iy, RAIL - 6, 15);
            if (hot) Draw.round(g, wx + 3, iy, RAIL - 6, 15, 3.5f, t.c("slot.hover"));
            Icons.draw(g, icons[i], wx + RAIL / 2f - 4, iy + 3.5f, 8, hot ? t.c("text.primary") : t.c("text.muted"));
            hits.add(wx + 3, iy, RAIL - 6, 15, b -> railOpen = true);
            if (hot) tip = List.of(Component.translatable(tips[i]).getString());
        }
        int py = bottom - 6 - 15;
        boolean hot = Kit.over(mx, my, wx + 3, py, RAIL - 6, 15);
        if (hot) Draw.round(g, wx + 3, py, RAIL - 6, 15, 3.5f, t.c("slot.hover"));
        Icons.draw(g, Icons.Shape.PLUS, wx + RAIL / 2f - 4, py + 3.5f, 8, hot ? t.c("text.primary") : t.c("text.muted"));
        hits.add(wx + 3, py, RAIL - 6, 15, b -> pointHere());
        if (hot) tip = List.of(Component.translatable("rysmap.screen.point_here").getString());
    }

    /** Подсказка от частей окна (страница настроек). */
    void tooltip(List<String> lines) {
        tip = lines;
    }

    /** Для автотеста: раскрыть рейку. */
    public void railForTest(boolean open) {
        railOpen = open;
    }

    // ---- этажи пещер (М5) ----

    /** id тайлов полотна: поверхность или этаж. */
    String tileId() {
        String dim = dimension.location().toString();
        return caves ? works.repka.rysmap.scan.Floors.id(dim, floor) : dim;
    }

    private boolean playerHere() {
        LocalPlayer p = Minecraft.getInstance().player;
        return p != null && p.level().dimension().equals(dimension);
    }

    void stepFloor(int d) {
        MapSession s = ClientEntry.session();
        int lo = s != null && playerHere() ? s.minFloor() : -4, hi = s != null && playerHere() ? s.maxFloor() : 19;
        floor = Math.max(lo, Math.min(hi, floor + d));
    }

    /** Места плашек полосы «Мира» в этом кадре: над ними полотно не тянется и не даёт подсказок чанка. */
    private final List<int[]> barBoxes = new ArrayList<>();
    /** Низ полосы режимов и «Мира»: плашка подсветки встаёт под ней. */
    private int barBottom;

    /** Пилюля сегмента полосы «Мира»: значок и подпись (или только значок), высота 14. */
    private static final int SEG_PILL_H = 14;

    private static int segPillWidth(String label, boolean active, boolean labels) {
        if (!labels) return 18;
        return (int) Math.ceil(Draw.labelWidth(label, 12, active ? Weight.MEDIUM : Weight.REGULAR)) + 9 + 12;
    }

    /**
     * Полоса «Мира» сверху полотна (0.2.12, вариант 5 автора 20.11; макеты {@code 10}, {@code 21}, {@code 22}): справа от
     * «Обзор | Занять» плашка со списком измерения и «Поверхность | Пещеры» (в Нижнем мире «Срез | Этажи»), под ней
     * строка этажа со стрелками, когда включены пещеры. Сервер может выключить пещеры: сегмент тогда серый с подсказкой.
     * Где что встаёт и что уступает место, решает {@link WorldBar}.
     */
    private void worldBar(GuiGraphics g, Theme t, int modesW, int mx, int my) {
        boolean allowed = works.repka.rysmap.client.ServerRules.cavesAllowed();
        if (!allowed) caves = false;
        MapSession s = ClientEntry.session();
        boolean nether = s != null && playerHere() && s.ceiling();
        String a = Component.translatable(nether ? "rysmap.cave.slice" : "rysmap.cave.surface").getString();
        String b = Component.translatable(nether ? "rysmap.cave.floors" : "rysmap.cave.caves").getString();
        String dimName = dimensionName(dimension.location().toString());
        int dropPref = Kit.dropdownWidth(dimName, 150), dropMin = Math.min(dropPref, 64);
        int segFull = 2 + segPillWidth(a, !caves, true) + segPillWidth(b, caves, true);
        int segIcons = 2 + 18 + 18;
        String floorText = Component.translatable("rysmap.cave.floor_short", Minimap.group(floor),
            Minimap.group(works.repka.rysmap.scan.Floors.bottom(floor)), Minimap.group(works.repka.rysmap.scan.Floors.top(floor))).getString();
        int floorW = caves ? (int) Math.ceil(6 + 8 + 4 + Draw.labelWidth(floorText, 12, Weight.MEDIUM) + 6 + 14 + 1 + 14 + 2) : 0;
        int right = visibleRight();
        WorldBar.Plan plan = WorldBar.plan(cx0 + 6, cy0 + 6, right - 6 - TOOL * 3 - 6 - 6, right - 6, modesW, dropPref, dropMin, segFull, segIcons, floorW);
        if (plan.modes() != null) barBoxes.add(new int[]{plan.modes().x(), plan.modes().y(), plan.modes().w(), WorldBar.H});

        // плашка мира: список измерения и сегменты
        WorldBar.Box w = plan.world();
        barPlate(g, t, w.x(), w.y(), w.w(), WorldBar.H);
        int dx = w.x() + WorldBar.PAD;
        int dw = Kit.dropdown(g, t, hits, dimDrop, dx, w.y() + 2, plan.dropW(), dimName, false, mx, my);
        if (dw < Draw.labelWidth(dimName, 12.5f, Weight.REGULAR) + 19 && Kit.over(mx, my, dx, w.y() + 2, dw, Kit.DROP_H) && !dimDrop.open) tip = List.of(dimName);
        int px = dx + plan.dropW() + WorldBar.INNER;
        Draw.rect(g, px - 2, w.y() + 4, 1, WorldBar.H - 8, t.c("panel.border"));
        px += 1;
        boolean labels = plan.segLabels();
        px += segPill(g, t, px, w.y() + 2, Icons.Shape.SUN, a, !caves, true, labels, mx, my, () -> caves = false);
        int bx = px;
        int bw = segPill(g, t, px, w.y() + 2, Icons.Shape.CAVE, b, caves, allowed, labels, mx, my, () -> caves = true);
        if (!allowed && Kit.over(mx, my, bx, w.y() + 2, bw, SEG_PILL_H)) tip = List.of(Component.translatable("rysmap.cave.off_server").getString());

        // строка этажа (макет 22): значок, «Этаж 3 · y 48…63», стрелки ниже и выше
        WorldBar.Box f = plan.floor();
        if (f != null) {
            barPlate(g, t, f.x(), f.y(), f.w(), WorldBar.H);
            float cy = f.y() + WorldBar.H / 2f;
            Icons.draw(g, Icons.Shape.LAYERS, f.x() + 6, cy - 4, 8, t.c("text.muted"));
            int arrows = f.x() + f.w() - 2 - 14 - 1 - 14;
            Draw.label(g, Draw.ellipsize(floorText, arrows - 6 - (f.x() + 18), 12, Weight.MEDIUM), f.x() + 18, cy, 12, Weight.MEDIUM, t.c("text.primary"));
            boolean hotDown = Kit.over(mx, my, arrows, f.y() + 2, 14, 14), hotUp = Kit.over(mx, my, arrows + 15, f.y() + 2, 14, 14);
            if (hotDown) Draw.round(g, arrows, f.y() + 2, 14, 14, 3.5f, Draw.alpha(t.c("filter.active.bg"), 0.5f));
            if (hotUp) Draw.round(g, arrows + 15, f.y() + 2, 14, 14, 3.5f, Draw.alpha(t.c("filter.active.bg"), 0.5f));
            Icons.draw(g, Icons.Shape.DOWN, arrows + 3, f.y() + 5, 8, hotDown ? t.c("text.primary") : t.c("text.muted"));
            Icons.draw(g, Icons.Shape.UP, arrows + 18, f.y() + 5, 8, hotUp ? t.c("text.primary") : t.c("text.muted"));
            hits.add(arrows, f.y() + 2, 14, 14, btn -> stepFloor(-1));
            hits.add(arrows + 15, f.y() + 2, 14, 14, btn -> stepFloor(1));
            if (hotDown || hotUp) tip = List.of(Component.translatable("rysmap.cave.wheel").getString());
        }
        barBottom = plan.bottom();
    }

    /** Подложка плашки на полотне: как у «Обзор | Занять»; нажатия мимо кнопок плашки не уходят в полотно. */
    private void barPlate(GuiGraphics g, Theme t, int x, int y, int w, int h) {
        barBoxes.add(new int[]{x, y, w, h});
        hits.add(x, y, w, h, b -> {});
        if (t.beveled()) t.input(g, x, y, w, h, false);
        else Draw.roundBox(g, x, y, w, h, 4.5f, Draw.alpha(t.c("panel.bg"), 0.92f), t.c("panel.border"));
    }

    private int segPill(GuiGraphics g, Theme t, int x, int y, Icons.Shape icon, String label, boolean active, boolean enabled, boolean labels, int mx, int my, Runnable run) {
        int h = SEG_PILL_H, w = segPillWidth(label, active, labels);
        Weight weight = active ? Weight.MEDIUM : Weight.REGULAR;
        boolean hot = enabled && Kit.over(mx, my, x, y, w, h);
        if (active) Draw.round(g, x, y, w, h, 4f, t.c("filter.active.bg"));
        else if (hot) Draw.round(g, x, y, w, h, 4f, Draw.alpha(t.c("filter.active.bg"), 0.5f));
        int fg = !enabled ? t.c("text.dim") : active || hot ? t.c("text.primary") : t.c("text.muted");
        if (labels) {
            Icons.draw(g, icon, x + 6, y + 3.5f, 7, fg);
            Draw.label(g, label, x + 15, y + h / 2f, 12, weight, fg);
        } else {
            Icons.draw(g, icon, x + (w - 8) / 2f, y + 3, 8, fg);
            if (Kit.over(mx, my, x, y, w, h)) tip = List.of(label);
        }
        if (enabled) hits.add(x, y, w, h, b -> {
            if (b == 0) run.run();
        });
        return w;
    }

    /** Для автотеста: показать измерение по id (длинное имя в полосе «Мира»); пустая строка возвращает к игроку. */
    public void dimensionForTest(String id) {
        if (id.isEmpty()) toPlayer();
        else switchTo(id);
    }

    /** Для автотеста: снять выбор точки и чужой метки. */
    public void clearSelectionForTest() {
        selected = null;
        panelMarker = null;
    }

    /** Для автотеста: пещеры и этаж. */
    public void cavesForTest(boolean on, int f) {
        caves = on;
        floor = f;
    }

    // ---- вкладки и режимы модов (ядро 1.12) ----

    private static <T> T safe(java.util.function.Supplier<T> call, T fallback) {
        try {
            T v = call.get();
            return v == null ? fallback : v;
        } catch (Throwable e) {
            works.repka.rysmap.RYSMap.LOG.error("[rysmap] a mod tab or mode crashed", e);
            return fallback;
        }
    }

    private static boolean safeAvailable(MapApi.Tab t) {
        return safe(t::available, false);
    }

    private @Nullable List<String> modeTooltip(int mx, int my) {
        MapApi.ModeView view = modeView;
        if (view == null) return null;
        List<Component> lines = safe(() -> view.tooltip(surface, mx, my), null);
        if (lines == null) return null;
        List<String> out = new ArrayList<>();
        for (Component c : lines) out.add(c.getString());
        return out;
    }

    /** Данные панели чужой метки этого кадра или null (метка в другом измерении, мод вернул null или упал). */
    private MapApi.@Nullable Panel markerPanel() {
        MapApi.Marker m = panelMarker;
        if (m == null || m.panel() == null || !m.dimension().equals(dimension)) return null;
        MapApi.Panel p = safe(() -> m.panel().get(), null);
        if (p == null) panelMarker = null;
        return p;
    }

    void closeMarkerPanel() {
        panelMarker = null;
    }

    MapApi.@Nullable Tab tab() {
        return tab;
    }

    /** Поле окна точки или поиска в фокусе: клавиши идут туда. */
    private boolean anyFieldFocused() {
        if (search.focused()) return true;
        if (editor != null) for (works.repka.ryscore.ui.Field f : editor.fields()) if (f.isFocused()) return true;
        return false;
    }

    /** Карта к месту результата поиска; своя точка открывает панель. */
    void goTo(ResourceKey<Level> dim, double x, double z, PointStore.@Nullable Point point) {
        closeSettings();
        setTab(null);
        menu = null;
        if (!dim.equals(dimension)) multi.clear();
        dimension = dim;
        centerX = x;
        centerZ = z;
        if (point != null) selectPoint(point, true);
    }

    /** Вкладка мода или карта (null). */
    public void setTab(MapApi.@Nullable Tab next) {
        if (next == tab) return;
        MapApi.Tab old = tab;
        if (old != null) safe(() -> {
            old.closed();
            return Boolean.TRUE;
        }, Boolean.TRUE);
        tab = next;
        menu = null;
        if (next != null) safe(() -> {
            next.opened();
            return Boolean.TRUE;
        }, Boolean.TRUE);
    }

    /** Режим полотна или «Обзор» (null). */
    public void setMode(MapApi.@Nullable Mode next) {
        MapApi.ModeView old = modeView;
        if (old != null) safe(() -> {
            old.close();
            return Boolean.TRUE;
        }, Boolean.TRUE);
        modeView = null;
        mode = null;
        modeMouse = false;
        if (next != null) {
            MapApi.ModeView v = safe(() -> next.open(surface), null);
            if (v != null) {
                mode = next;
                modeView = v;
                selected = null;
                zoom = Math.max(zoom, minZoom());
            }
        }
    }

    @Override
    public void removed() {
        works.repka.rysmap.client.PlacesLayer.editor(null);
        if (keysHintShown && !works.repka.rysmap.client.ClientConfig.get().keysHintSeen
            && !(Minecraft.getInstance().screen instanceof net.minecraft.client.gui.screens.options.controls.KeyBindsScreen)) {
            works.repka.rysmap.client.ClientConfig.get().keysHintSeen = true;
            works.repka.rysmap.client.ClientConfig.get().save();
        }
        MapSession session = ClientEntry.session();
        if (session != null) session.viewFloor(null);
        setMode(null);
        setTab(null);
        super.removed();
    }

    /** Для {@link works.repka.rysmap.api.MapApiImpl#openTab}. */
    public static void openTab(ResourceLocation id) {
        if (!(Minecraft.getInstance().screen instanceof MapScreen)) open();
        if (Minecraft.getInstance().screen instanceof MapScreen s)
            for (MapApi.Tab t : MapApi.tabs()) if (t.id().equals(id) && safeAvailable(t)) s.setTab(t);
    }

    /** Для {@link works.repka.rysmap.api.MapApiImpl#openMode}. */
    public static void openMode(ResourceLocation id, MapApi.@Nullable Target at) {
        if (at != null) open(at);
        else if (!(Minecraft.getInstance().screen instanceof MapScreen)) open();
        if (Minecraft.getInstance().screen instanceof MapScreen s) {
            s.setTab(null);
            for (MapApi.Mode m : MapApi.modes()) if (m.id().equals(id) && safe(m::available, false)) s.setMode(m);
        }
    }

    /** «Обзор | режимы модов» слева сверху полотна (макет {@code 10}); без режимов ничего. Возвращает ширину или 0. */
    private int modes(GuiGraphics g, Theme t, int mx, int my) {
        List<MapApi.Mode> list = new ArrayList<>();
        for (MapApi.Mode m : MapApi.modes()) if (safe(m::available, false)) list.add(m);
        if (list.isEmpty()) {
            if (mode != null) setMode(null);
            return 0;
        }
        int x = cx0 + 6, y = cy0 + 6;
        String overview = Component.translatable("rysmap.screen.mode.overview").getString();
        float w = 4 + modePillWidth(overview, mode == null);
        for (MapApi.Mode m : list) w += 1 + modePillWidth(m.name().getString(), mode == m);
        int bw = (int) Math.ceil(w), bh = 18;
        hits.add(x, y, bw, bh, b -> {});
        if (t.beveled()) t.input(g, x, y, bw, bh, false);
        else Draw.roundBox(g, x, y, bw, bh, 4.5f, Draw.alpha(t.c("panel.bg"), 0.92f), t.c("panel.border"));
        int px = x + 2;
        px += modePill(g, t, px, y + 2, Icons.Shape.COMPASS, overview, mode == null, mx, my, () -> setMode(null)) + 1;
        for (MapApi.Mode m : list) px += modePill(g, t, px, y + 2, m.icon(), m.name().getString(), mode == m, mx, my, () -> setMode(m)) + 1;
        return bw;
    }

    private static int modePillWidth(String label, boolean active) {
        return (int) Math.ceil(Draw.labelWidth(label, 12.5f, active ? Weight.MEDIUM : Weight.REGULAR)) + 12 + 12;
    }

    private int modePill(GuiGraphics g, Theme t, int x, int y, Icons.Shape icon, String label, boolean active, int mx, int my, Runnable run) {
        Weight weight = active ? Weight.MEDIUM : Weight.REGULAR;
        int w = modePillWidth(label, active), h = 14;
        boolean hot = Kit.over(mx, my, x, y, w, h);
        if (active) Draw.round(g, x, y, w, h, 4f, t.c("filter.active.bg"));
        else if (hot) Draw.round(g, x, y, w, h, 4f, Draw.alpha(t.c("filter.active.bg"), 0.5f));
        int fg = active ? t.c("text.primary") : t.c("text.muted");
        Icons.draw(g, icon, x + 5, y + 3, 8, fg);
        Draw.label(g, label, x + 17, y + h / 2f, 12.5f, weight, fg);
        hits.add(x, y, w, h, b -> run.run());
        return w;
    }

    /** Правая панель режима поверх полотна. */
    private void modePanel(GuiGraphics g, Theme t, int mx, int my) {
        if (modeView == null) return;
        MapApi.PanelView pv = safe(modeView::panel, null);
        if (pv == null) return;
        int w = pv.width(), x = cx0 + cw - w;
        hits.add(x, cy0, w, ch, b -> {});
        Draw.rect(g, x, cy0, w - 1, ch - 1, t.c("panel.bg"));
        Draw.rect(g, x, cy0, 1, ch - 1, t.c("panel.border"));
        try {
            pv.render(g, t, x, cy0, w, ch, hits, mx, my);
        } catch (Throwable e) {
            works.repka.rysmap.RYSMap.LOG.error("[rysmap] mode panel crashed", e);
        }
    }

    /** Полотно для режимов модов: координаты окна, тот же перевод, что у карты. */
    private final class CanvasSurface implements MapApi.Surface {
        @Override public ResourceKey<Level> dimension() { return dimension; }
        @Override public int x() { return cx0; }
        @Override public int y() { return cy0; }
        @Override public int width() { return visibleRight() - cx0; }
        @Override public int height() { return ch; }
        @Override public double pixelsPerBlock() { return zoom; }
        @Override public double screenX(double blockX) { return sx(blockX); }
        @Override public double screenY(double blockZ) { return sy(blockZ); }
        @Override public double blockX(double screenX) { return MapScreen.this.blockX(screenX); }
        @Override public double blockZ(double screenY) { return MapScreen.this.blockZ(screenY); }

        @Override
        public void center(double blockX, double blockZ) {
            centerX = blockX;
            centerZ = blockZ;
        }

        @Override
        public void zoom(double pixelsPerBlock) {
            setZoom(pixelsPerBlock);
        }
    }

    // ---- телепорт и строка сообщения ----

    /** Телепорт в столбец карты: место ищет сервер (макет {@code 15b}, этап М8). Отказ приходит строкой сообщения. */
    void teleport(ResourceKey<Level> dim, int x, int z) {
        // в пещерах место ищется у пола показанного этажа
        int hint = caves && dim.equals(dimension) ? works.repka.rysmap.scan.Floors.bottom(floor) + 1 : works.repka.rysmap.server.SafeSpot.NO_HINT;
        works.repka.rysmap.client.ServerRules.teleport(dim, x, hint, z);
    }

    /** Телепорт прошёл: карта встаёт на игрока. */
    public void arrived() {
        toPlayer();
    }

    /** Строка сообщения внизу полотна (макет {@code 24}): значок, заголовок жирным, пояснение, крестик. Одна за раз. */
    private void message(GuiGraphics g, Theme t, int mx, int my) {
        works.repka.rysmap.client.ServerRules.Message m = works.repka.rysmap.client.ServerRules.message();
        if (m == null && modeView != null) {
            Component text = safe(modeView::message, null);
            if (text != null) m = new works.repka.rysmap.client.ServerRules.Message(text, Component.empty());
        }
        if (m == null) return;
        String title = m.title().getString(), text = m.text().getString();
        float size = 12.5f;
        int right = visibleRight();
        float maxW = Math.min(360, right - cx0 - 24);
        float tw = Draw.labelWidth(title, size, Weight.SEMIBOLD);
        String body = Draw.ellipsize(text, Math.max(20, maxW - 8 - 12 - tw - 4 - 16), size, Weight.REGULAR);
        float bw = Draw.labelWidth(body, size, Weight.REGULAR);
        int w = (int) Math.ceil(8 + 12 + tw + 4 + bw + 6 + 10 + 6);
        int h = 18;
        int x = (int) (cx0 + (right - cx0 - w) / 2f), y = cy0 + ch - 6 - TOOL - 4 - h;
        g.pose().pushPose();
        g.pose().translate(0, 0, 300);
        Draw.roundBox(g, x, y, w, h, 5, t.c("tooltip.bg"), t.c("panel.border"));
        float cy = y + h / 2f;
        Icons.draw(g, Icons.Shape.WARN, x + 7, cy - 4, 8, t.c("state.warn"));
        Draw.label(g, title, x + 20, cy, size, Weight.SEMIBOLD, t.c("text.primary"));
        Draw.label(g, body, x + 20 + tw + 4, cy, size, Weight.REGULAR, t.c("text.secondary"));
        int crossX = x + w - 6 - 8;
        boolean hot = Kit.over(mx, my, crossX - 2, y + 3, 12, 12);
        Draw.cross(g, crossX, (int) cy - 3, hot ? t.c("text.primary") : t.c("text.muted"));
        hits.add(crossX - 2, y + 3, 12, 12, b -> works.repka.rysmap.client.ServerRules.closeMessage());
        g.pose().popPose();
    }

    // ---- координаты ----

    float sx(double blockX) {
        return (float) (cx0 + cw / 2.0 + (blockX - centerX) * zoom);
    }

    float sy(double blockZ) {
        return (float) (cy0 + ch / 2.0 + (blockZ - centerZ) * zoom);
    }

    double blockX(double screenX) {
        return centerX + (screenX - cx0 - cw / 2.0) / zoom;
    }

    double blockZ(double screenY) {
        return centerZ + (screenY - cy0 - ch / 2.0) / zoom;
    }

    static Theme slate() {
        for (Theme t : ThemeManager.all()) if (t.id.equals("ryscore:slate")) return t;
        return ThemeManager.get();
    }

    // ---- ввод ----

    void toPlayer() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        dimension = p.level().dimension();
        centerX = p.getX();
        centerZ = p.getZ();
    }

    void switchTo(String id) {
        ResourceLocation loc = ResourceLocation.tryParse(id);
        if (loc == null) return;
        ResourceKey<Level> next = ResourceKey.create(Registries.DIMENSION, loc);
        if (next.equals(dimension)) return;
        dimension = next;
        multi.clear(); // выбор Shift+кликом только в видимом измерении (перепроверка 18.11, пункт 3)
        LocalPlayer p = Minecraft.getInstance().player;
        if (p != null && p.level().dimension().equals(dimension)) toPlayer();
        else {
            centerX = 0;
            centerZ = 0;
        }
    }

    /** «Точка здесь» в сайдбаре: окно новой точки на месте игрока. */
    void pointHere() {
        LocalPlayer p = Minecraft.getInstance().player;
        if (p == null) return;
        MapApi.Spot spot = new MapApi.Spot(p.level().dimension(), p.getBlockX(), p.getBlockY(), p.getBlockZ(), p.getBlockX() >> 4, p.getBlockZ() >> 4);
        float ax = sx(p.getX()), ay = sy(p.getZ());
        if (!p.level().dimension().equals(dimension) || ax < cx0 || ax > cx0 + cw || ay < cy0 || ay > cy0 + ch) {
            ax = cx0 + 20;
            ay = cy0 + ch / 2f;
        }
        openEditor(spot, (int) ax, (int) ay);
    }

    private void zoomAt(double x, double y, int dir) {
        double bx = blockX(x), bz = blockZ(y);
        zoom = Math.max(minZoom(), Math.min(MAX_ZOOM, dir > 0 ? zoom * 2 : zoom / 2));
        // точка под курсором остаётся под курсором
        centerX = bx - (x - cx0 - cw / 2.0) / zoom;
        centerZ = bz - (y - cy0 - ch / 2.0) / zoom;
    }

    @Override
    protected boolean onPress(double x, double y, int button) {
        if (search.focused() && dialog == null) {
            if (hits.click(x, y, button)) return true;
            search.focus(false);
        }
        if (settings != null) {
            hits.click(x, y, button);
            return true;
        }
        if (railOpen && compact() && !Kit.over(x, y, wx, cy0, SIDEBAR, ch)) {
            railOpen = false;
            if (Kit.over(x, y, cx0, cy0, cw, ch)) return true;
        }
        if (tab != null) {
            if (hits.click(x, y, button)) return true;
            MapApi.Tab current = tab;
            return safe(() -> current.mouse(x, y, button, MapApi.MouseAction.PRESS), false);
        }
        if (dialog != null) {
            hits.click(x, y, button);
            return true;
        }
        if (editor != null && editor.over(x, y)) {
            for (works.repka.ryscore.ui.Field f : editor.fields()) {
                if (f.isMouseOver(x, y)) {
                    for (works.repka.ryscore.ui.Field o : editor.fields()) o.setFocused(false);
                    f.setFocused(true);
                    setFocused(f);
                    f.mouseClicked(x, y, button);
                    return true;
                }
            }
            hits.click(x, y, button);
            return true;
        }
        if (menu != null) {
            if (!menu.click(hits, x, y, button)) menu = null;
            return true;
        }
        if (hits.click(x, y, button)) return true;
        if (!Kit.over(x, y, cx0, cy0, cw, ch)) return super.onPress(x, y, button);
        MapApi.ModeView view = modeView;
        if (view != null && x < visibleRight() && safe(() -> view.mouse(surface, x, y, button, MapApi.MouseAction.PRESS), false)) {
            modeMouse = true;
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            openMenu((int) x, (int) y);
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            dragging = true;
            dragged = false;
            return true;
        }
        return false;
    }

    @Override
    protected boolean onRelease(double x, double y, int button) {
        if (tab != null) {
            MapApi.Tab current = tab;
            return safe(() -> current.mouse(x, y, button, MapApi.MouseAction.RELEASE), false);
        }
        if (modeMouse) {
            modeMouse = false;
            MapApi.ModeView view = modeView;
            if (view != null) safe(() -> view.mouse(surface, x, y, button, MapApi.MouseAction.RELEASE), false);
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && dragging) {
            dragging = false;
            if (!dragged) clickMarker(x, y);
            return true;
        }
        return super.onRelease(x, y, button);
    }

    void clickMarker(double mx, double my) {
        for (MapApi.Layer layer : Layers.shown()) {
            for (MapApi.Marker m : Layers.markers(layer, dimension)) {
                if (Math.abs(mx - sx(m.x())) <= 6 && Math.abs(my - sy(m.z())) <= 6) {
                    if (markerClicked(layer, m)) return;
                    if (m.panel() != null) {
                        panelMarker = m;
                        selected = null;
                        return;
                    }
                    if (m.click() != null) {
                        m.click().run();
                        return;
                    }
                }
            }
        }
        works.repka.rysmap.hud.Entities.Dot d = lastHoverDot;
        if (d != null && d.player() && Math.abs(mx - sx(d.x())) <= 6 && Math.abs(my - sy(d.z())) <= 6) {
            // клик по игроку: меню «К игроку, Позвать, В путь, Пожаловаться» (макет Essentials 06); без «Мест» на сервере путь
            if (works.repka.rysmap.client.PlacesClient.data().present) openPlayerMenu(d, (int) mx, (int) my);
            else MapApi.get().track(MapApi.Target.builder(dimension, d.x(), d.y(), d.z()).radius(4).label(Component.literal(d.name())).build());
            return;
        }
        canvasClicked();
    }

    /** Свои точки открывают панель; true, если обработано. */
    boolean markerClicked(MapApi.Layer layer, MapApi.Marker m) {
        if (!layer.id().equals(PointsLayer.ID)) return false;
        MapSession s = ClientEntry.session();
        PointStore.Point p = s == null ? null : s.points().find(m.id());
        if (p == null) return false;
        selectPoint(p, false);
        return true;
    }

    /** Клик по пустому месту полотна: закрыть окно точки, иначе снять выбор. */
    void canvasClicked() {
        if (editor != null) closeEditor();
        else {
            selected = null;
            panelMarker = null;
        }
    }

    /** Для автотеста: открыть панель чужой метки. */
    public void markerPanelForTest(MapApi.Marker m) {
        selected = null;
        panelMarker = m;
    }

    @Override
    protected boolean onDrag(double x, double y, int button, double dx, double dy) {
        if (tab != null) {
            MapApi.Tab current = tab;
            return safe(() -> current.mouse(x, y, button, MapApi.MouseAction.DRAG), false);
        }
        if (modeMouse) {
            MapApi.ModeView view = modeView;
            if (view != null) safe(() -> view.mouse(surface, x, y, button, MapApi.MouseAction.DRAG), false);
            return true;
        }
        if (dragging && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            centerX -= dx / zoom;
            centerZ -= dy / zoom;
            if (Math.abs(dx) + Math.abs(dy) > 0.5) dragged = true;
            return true;
        }
        return super.onDrag(x, y, button, dx, dy);
    }

    @Override
    protected boolean onScroll(double x, double y, double scrollX, double scrollY) {
        if (settings != null) return settings.scrolled(x, y, scrollY);
        if (tab != null) {
            MapApi.Tab current = tab;
            return safe(() -> current.scroll(x, y, scrollY), false);
        }
        if (modeView != null) {
            MapApi.PanelView pv = safe(modeView::panel, null);
            if (pv != null && x >= visibleRight() && Kit.over(x, y, cx0, cy0, cw, ch)) return safe(() -> pv.scroll(x, y, scrollY), false);
        }
        if (dimDrop.scrolled(x, y, scrollY)) return true;
        if ((!compact() || railOpen) && Kit.over(x, y, wx, listTop, SIDEBAR, listBottom - listTop)) {
            listScroll.by((float) (-scrollY * ROW * 2));
            return true;
        }
        if (!Kit.over(x, y, cx0, cy0, cw, ch) || scrollY == 0) return false;
        if (caves && hasControlDown()) {
            stepFloor(scrollY > 0 ? 1 : -1);
            return true;
        }
        zoomAt(x, y, scrollY > 0 ? 1 : -1);
        return true;
    }

    /** Масштаб окна, единиц на блок (автотест, будущая настройка). */
    public void setZoom(double z) {
        zoom = Math.max(minZoom(), Math.min(MAX_ZOOM, z));
    }

    /** Самый мелкий масштаб: режим может не пускать дальше ({@link MapApi.ModeView#minChunkSize()}). */
    private double minZoom() {
        float chunk = modeView == null ? 0 : safe(modeView::minChunkSize, 0f);
        return Math.max(MIN_ZOOM, chunk / 16.0);
    }

    /** Для автотеста: меню правой кнопки чуть правее и ниже середины полотна. */
    /**
     * Меню игрока (макет Essentials 06): чужому только запрос, к своим по команде без запроса, если команда дала право
     * {@code rysmap:team_tp}, а «Позвать к себе» спрашивает и их. «Пожаловаться» только с RYSHelm: открывает чат с {@code /report <ник> }.
     */
    void openPlayerMenu(works.repka.rysmap.hud.Entities.Dot d, int x, int y) {
        var data = works.repka.rysmap.client.PlacesClient.data();
        boolean team = d.kind() == works.repka.rysmap.hud.Entities.Kind.TEAM;
        boolean direct = team && data.teamTp;
        String req = Component.translatable(direct ? "rysmap.player.no_request" : "rysmap.player.request").getString();
        java.util.Map<ResourceLocation, String> hints = new java.util.HashMap<>();
        List<MapApi.MenuItem> items = new ArrayList<>();
        ResourceLocation to = ResourceLocation.fromNamespaceAndPath("rysmap", "player_to"), here = ResourceLocation.fromNamespaceAndPath("rysmap", "player_here");
        boolean can = data.allowed(works.repka.rysmap.places.PlaceRules.Fn.REQUEST);
        String id = d.id().toString();
        items.add(MapApi.MenuItem.builder(to, Component.translatable(direct ? "rysmap.player.to_team" : "rysmap.player.to")).icon(Icons.Shape.TELEPORT)
            .enabled(sp -> can).run(sp -> works.repka.rysmap.client.PlacesClient.op("tpa", works.repka.rysmap.client.PlacesClient.obj("id", id))).build());
        items.add(MapApi.MenuItem.builder(here, Component.translatable("rysmap.player.here")).icon(Icons.Shape.USERS)
            .enabled(sp -> can).run(sp -> works.repka.rysmap.client.PlacesClient.op("tpahere", works.repka.rysmap.client.PlacesClient.obj("id", id))).build());
        hints.put(to, req);
        hints.put(here, Component.translatable("rysmap.player.request").getString()); // зовут другого: его спросят всегда
        items.add(MapApi.MenuItem.builder(ResourceLocation.fromNamespaceAndPath("rysmap", "player_route"), Component.translatable("rysmap.place.route"))
            .icon(Icons.Shape.TARGET).run(sp -> MapApi.get().track(MapApi.Target.builder(dimension, d.x(), d.y(), d.z()).radius(4).label(Component.literal(d.name())).build())).build());
        items.add(MapApi.MenuItem.builder(ResourceLocation.fromNamespaceAndPath("rysmap", "player_msg"), Component.translatable("rysmap.player.message"))
            .icon(Icons.Shape.CHAT).run(sp -> Minecraft.getInstance().setScreen(new net.minecraft.client.gui.screens.ChatScreen("/msg " + d.name() + " "))).build());
        if (net.neoforged.fml.ModList.get().isLoaded("ryshelm")) {
            ResourceLocation rep = ResourceLocation.fromNamespaceAndPath("rysmap", "player_report");
            items.add(MapApi.MenuItem.builder(rep, Component.translatable("rysmap.player.report")).icon(Icons.Shape.FLAG)
                .run(sp -> Minecraft.getInstance().setScreen(new net.minecraft.client.gui.screens.ChatScreen("/report " + d.name() + " "))).build());
            hints.put(rep, "RYSHelm");
        }
        LocalPlayer me = Minecraft.getInstance().player;
        String dist = me == null ? "" : " · " + Words.distance(Math.sqrt((d.x() - me.getX()) * (d.x() - me.getX()) + (d.z() - me.getZ()) * (d.z() - me.getZ())));
        String title = d.name() + (team ? " · " + Component.translatable("rysmap.player.own_team").getString() : "") + dist;
        int bx = (int) Math.floor(d.x()), bz = (int) Math.floor(d.z());
        MapApi.Spot spot = new MapApi.Spot(dimension, bx, (int) Math.floor(d.y()), bz, Math.floorDiv(bx, 16), Math.floorDiv(bz, 16));
        menu = buildMenu(x, y, spot, items, title, hints);
    }

    /** Для автотеста: меню игрока у метки. */
    public void playerMenuForTest(java.util.UUID id, String name, boolean team, double bx, double bz) {
        works.repka.rysmap.hud.Entities.Dot d = new works.repka.rysmap.hud.Entities.Dot(id, bx, 64, bz,
            team ? works.repka.rysmap.hud.Entities.Kind.TEAM : works.repka.rysmap.hud.Entities.Kind.PLAYER, name, null);
        openPlayerMenu(d, (int) sx(bx) + 8, (int) sy(bz) - 4);
    }

    // ---- места (0.2.0, макет Essentials 04) ----

    /** Какое место сервера правится в окне точки: null — своя точка, "" — новое место сервера. */
    private @Nullable String placeEditing;
    private works.repka.rysmap.client.PlacesClient.@Nullable Place placeEdited;
    /** Раскрыт ли список мест сервера и «Назад» целиком. */
    private boolean placesAll, backAll;

    /** Окно правки места сервера: то же окно точки (имя, значок, цвет), итог уходит на сервер. */
    public void editPlace(works.repka.rysmap.client.PlacesClient.@Nullable Place place, ResourceKey<Level> dim, int x, int y, int z) {
        int ax = (int) sx(x + 0.5), ay = (int) sy(z + 0.5);
        if (place == null) {
            setEditor(new PointEditor(null, dim.location().toString(), x, y, z, Component.translatable("rysmap.place.new_name").getString(), 0, ax, ay));
            editor.lifetimeRow = false;
            placeEditing = "";
        } else {
            PointStore.Point tmp = new PointStore.Point();
            tmp.dimension = dim.location().toString();
            tmp.x = x;
            tmp.y = y;
            tmp.z = z;
            tmp.name = place.name();
            tmp.icon = place.icon();
            tmp.color = place.color() < 0 ? 0 : place.color();
            setEditor(new PointEditor(tmp, tmp.dimension, x, y, z, tmp.name, tmp.color, ax, ay));
            editor.lifetimeRow = false;
            placeEditing = place.name();
        }
        placeEdited = place;
    }

    /** Итог окна правки места сервера на сервер; false, если правится своя точка. */
    private boolean submitPlace() {
        if (placeEditing == null || editor == null) return false;
        PointStore.Point p = editor.result();
        if (p == null) return true;
        if (placeEditing.isEmpty()) {
            ResourceKey<Level> dim = ResourceKey.create(Registries.DIMENSION, ResourceLocation.parse(p.dimension));
            com.google.gson.JsonObject o = works.repka.rysmap.client.PlacesClient.at(dim, p.x + 0.5, p.y, p.z + 0.5);
            o.remove("y"); // высоты с карты нет: сервер посадит на поверхность
            o.addProperty("name", p.name);
            o.addProperty("icon", p.icon);
            o.addProperty("color", p.color);
            o.addProperty("vis", "all");
            works.repka.rysmap.client.PlacesClient.op("setwarp", o);
        } else {
            com.google.gson.JsonObject e = new com.google.gson.JsonObject();
            e.addProperty("name", placeEditing);
            e.addProperty("newName", p.name);
            e.addProperty("icon", p.icon);
            e.addProperty("color", p.color);
            e.addProperty("note", placeEdited == null ? "" : placeEdited.note());
            e.addProperty("vis", placeEdited == null ? "all" : placeEdited.vis());
            works.repka.rysmap.client.PlacesClient.op("editwarp", e);
        }
        closeEditor();
        return true;
    }

    /** Карта к месту и его панель. */
    void goToPlace(works.repka.rysmap.client.PlacesClient.Place p) {
        goTo(p.key(), p.x(), p.z(), null);
        selected = null;
        panelMarker = works.repka.rysmap.client.PlacesLayer.marker(p);
    }

    /** Для автотеста: открыть панель места по имени (дом, место сервера). */
    public boolean placePanelForTest(String name) {
        for (var p : works.repka.rysmap.client.PlacesLayer.all(works.repka.rysmap.client.PlacesClient.data())) {
            if (p.name().equalsIgnoreCase(name) || works.repka.rysmap.client.PlacesLayer.name(p).equalsIgnoreCase(name)) {
                goToPlace(p);
                return true;
            }
        }
        return false;
    }

    /** Строки «Мест» в списке сайдбара: дома, дом команды, места сервера (3 и «ещё N»), «Назад» (3 и «ещё N»). */
    private List<Object> placeRows() {
        var d = works.repka.rysmap.client.PlacesClient.data();
        List<Object> rows = new ArrayList<>();
        if (!d.present) return rows;
        if (!d.homes.isEmpty()) {
            rows.add(new PlaceHead(Component.translatable("rysmap.screen.places.homes").getString(),
                Component.translatable("rysmap.screen.places.of", d.homes.size(), d.rules.homes).getString()));
            rows.addAll(d.homes);
        }
        if (d.teamHome != null) {
            rows.add(new PlaceHead(Component.translatable("rysmap.screen.places.team").getString(), ""));
            rows.add(d.teamHome);
        }
        if (!d.places.isEmpty()) {
            rows.add(new PlaceHead(Component.translatable("rysmap.screen.places.server").getString(), Integer.toString(d.places.size())));
            List<works.repka.rysmap.client.PlacesClient.Place> list = new ArrayList<>(d.places);
            LocalPlayer me = Minecraft.getInstance().player;
            String here = me == null ? "" : me.level().dimension().location().toString();
            list.sort(Comparator.comparing((works.repka.rysmap.client.PlacesClient.Place q) -> !q.dim().equals(here))
                .thenComparingDouble(q -> me == null ? 0 : (q.x() - me.getX()) * (q.x() - me.getX()) + (q.z() - me.getZ()) * (q.z() - me.getZ())));
            int show = placesAll ? list.size() : Math.min(3, list.size());
            rows.addAll(list.subList(0, show));
            if (list.size() > show) rows.add(new PlaceMore(list.size() - show, false));
        }
        if (!d.back.isEmpty()) {
            rows.add(new PlaceHead(Component.translatable("rysmap.screen.places.back").getString(), Integer.toString(d.back.size())));
            int show = backAll ? d.back.size() : Math.min(3, d.back.size());
            rows.addAll(d.back.subList(0, show));
            if (d.back.size() > show) rows.add(new PlaceMore(d.back.size() - show, true));
        }
        return rows;
    }

    private record PlaceHead(String title, String count) {}

    private record PlaceMore(int n, boolean back) {}

    private static int placeRowsHeight(List<Object> rows) {
        int h = 0;
        for (Object o : rows) h += o instanceof PlaceHead ? 10 : ROW;
        return h;
    }

    private float drawPlaces(GuiGraphics g, Theme t, List<Object> rows, int x0, int rw, float y, @Nullable LocalPlayer player, int mx, int my) {
        for (Object o : rows) {
            int iy = Math.round(y);
            if (o instanceof PlaceHead h) {
                Draw.label(g, h.title(), x0 + 8, y + 3.5f + 2.75f, 11, Weight.REGULAR, t.c("text.dim"));
                if (!h.count().isEmpty())
                    Draw.label(g, h.count(), x0 + rw - 4 - Draw.labelWidth(h.count(), 11, Weight.REGULAR), y + 6.25f, 11, Weight.REGULAR, t.c("text.dim"));
                y += 10;
                continue;
            }
            boolean hot = Kit.over(mx, my, x0, iy, rw, ROW) && my >= listTop && my < listBottom;
            if (o instanceof PlaceMore more) {
                String txt = Component.translatable("rysmap.screen.places.more", more.n()).getString();
                Draw.label(g, txt, x0 + 17, y + ROW / 2f, 12, Weight.REGULAR, hot ? t.c("text.primary") : t.c("link"));
                hits.add(x0, iy, rw, ROW, b -> {
                    if (more.back()) backAll = true;
                    else placesAll = true;
                });
                y += ROW;
                continue;
            }
            var p = (works.repka.rysmap.client.PlacesClient.Place) o;
            MapApi.Marker pm = panelMarker;
            boolean sel = pm != null && pm.id().equals(works.repka.rysmap.client.PlacesLayer.id(p));
            if (sel) Draw.round(g, x0, y, rw, ROW, 3.5f, t.c("tab.active.bg"));
            else if (hot) Draw.round(g, x0, y, rw, ROW, 3.5f, t.c("button.bg"));
            Draw.disc(g, x0 + 8.5f, y + ROW / 2f, 4.5f, works.repka.rysmap.client.PlacesLayer.color(p));
            Icons.draw(g, works.repka.rysmap.client.PlacesLayer.icon(p), x0 + 6f, y + ROW / 2f - 2.5f, 5, 0xFF15181F);
            String dd;
            if (player != null && player.level().dimension().location().toString().equals(p.dim())) {
                double dx = player.getX() - p.x(), dz = player.getZ() - p.z();
                dd = Words.distance(Math.sqrt(dx * dx + dz * dz));
            } else {
                dd = dimensionName(p.dim());
            }
            if (p.lock() != null) dd = Component.translatable("rysmap.screen.places.locked").getString();
            float dw = Draw.labelWidth(dd, 11, Weight.REGULAR);
            String nm = works.repka.rysmap.client.PlacesLayer.shortName(p);
            if (p.kind().equals("back") && p.at() > 0) {
                long ago = (System.currentTimeMillis() - p.at()) / 60_000;
                if (ago < 60) nm = nm + " · " + Component.translatable("rysmap.screen.places.ago", Math.max(1, ago)).getString();
            }
            Draw.label(g, Draw.ellipsize(nm, rw - 22 - dw, 12.5f, Weight.REGULAR), x0 + 17, y + ROW / 2f, 12.5f, Weight.REGULAR,
                sel || hot ? t.c("text.primary") : t.c("text.secondary"));
            Draw.label(g, dd, x0 + rw - 4 - dw, y + ROW / 2f, 11, Weight.REGULAR, p.lock() != null ? t.c("state.warn") : t.c("text.muted"));
            hits.add(x0, iy, rw, ROW, b -> goToPlace(p));
            y += ROW;
        }
        return y;
    }

    /**
     * Экспорт в PNG (0.2.4): видимая часть полотна или вся разведанная карта измерения. Файл в
     * {@code screenshots/rysmap/}, по готовности уведомление, клик открывает папку.
     */
    void exportPng(boolean all) {
        MapSession s = ClientEntry.session();
        if (s == null) return;
        String dim = dimension.location().toString();
        int[] box;
        if (all) {
            box = s.exploredBounds(dim);
            if (box == null) {
                works.repka.ryscore.ui.Notice.row(works.repka.ryscore.ui.Notice.MAP, "export").icon(Icons.Shape.MAP)
                    .title(Component.translatable("rysmap.export.empty").getString()).show();
                return;
            }
        } else {
            box = new int[]{(int) Math.floor(blockX(cx0)), (int) Math.floor(blockZ(cy0)), (int) Math.floor(blockX(visibleRight())) - 1,
                (int) Math.floor(blockZ(cy0 + ch)) - 1};
        }
        works.repka.rysmap.tile.MapExport.Plan plan = works.repka.rysmap.tile.MapExport.plan(box[0], box[1], box[2], box[3], works.repka.rysmap.tile.MapExport.MAX);
        String world = s.store.key().name().replaceAll("[^\\p{L}\\p{N}._-]+", "_");
        String time = java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
        java.nio.file.Path dir = Minecraft.getInstance().gameDirectory.toPath().resolve("screenshots").resolve("rysmap");
        java.nio.file.Path file = dir.resolve(world + "-" + dimension.location().getPath().replace('/', '_') + "-" + time + ".png");
        works.repka.ryscore.ui.Notice.row(works.repka.ryscore.ui.Notice.MAP, "export").icon(Icons.Shape.SAVE)
            .title(Component.translatable("rysmap.export.started", plan.width(), plan.height()).getString()).show();
        s.exportPng(dim, plan, file).whenComplete((path, err) -> Minecraft.getInstance().execute(() -> {
            if (err != null) {
                works.repka.rysmap.RYSMap.LOG.warn("[rysmap] export was not saved: {}", err.toString());
                works.repka.ryscore.ui.Notice.row(works.repka.ryscore.ui.Notice.MAP, "export").icon(Icons.Shape.WARN)
                    .title(Component.translatable("rysmap.export.failed").getString()).bad().show();
                return;
            }
            works.repka.rysmap.RYSMap.LOG.info("[rysmap] map export: {}", path);
            works.repka.ryscore.ui.Notice.card(works.repka.ryscore.ui.Notice.MAP, "export").icon(Icons.Shape.SAVE)
                .title(Component.translatable("rysmap.export.done").getString()).lines(path.getFileName().toString())
                .action(() -> net.minecraft.Util.getPlatform().openFile(dir.toFile())).millis(8000).show();
        }));
    }

    /** Для автотеста: экспорт вида. */
    public void exportForTest(boolean all) {
        exportPng(all);
    }

    /** Показанный этаж пещер или null (поверхность): высота места, поставленного с карты. */
    public @Nullable Integer shownFloor() {
        return caves ? floor : null;
    }

    public void openMenuForTest() {
        openMenu(cx0 + cw / 2 + 30, cy0 + ch / 2 + 20);
    }

    /** Для автотеста: раскрыть первое подменю открытого меню («Пинг ›»); подписи пунктов меню и подменю. */
    public List<String> openSubForTest() {
        List<String> out = new ArrayList<>();
        if (menu == null) return out;
        List<works.repka.ryscore.ui.ContextMenu.Item> items = menu.items();
        for (int i = 0; i < items.size(); i++) {
            works.repka.ryscore.ui.ContextMenu.Item it = items.get(i);
            if (it.submenu() && !it.children().isEmpty() && menu.openIndex() < 0) {
                menu.openSub(i);
                for (works.repka.ryscore.ui.ContextMenu.Item c : it.children()) out.add("  " + c.label());
            }
            out.add(it.label());
        }
        return out;
    }

    void openMenu(int x, int y) {
        int bx = (int) Math.floor(blockX(x)), bz = (int) Math.floor(blockZ(y));
        LocalPlayer p = Minecraft.getInstance().player;
        int by = p != null ? p.getBlockY() : 64;
        MapApi.Spot spot = new MapApi.Spot(dimension, bx, by, bz, Math.floorDiv(bx, 16), Math.floorDiv(bz, 16));
        List<MapApi.MenuItem> items = new ArrayList<>();
        for (MapApi.MenuItem item : MapApi.menus()) {
            try {
                if (item.visible(spot)) items.add(item);
            } catch (Throwable ignored) {
                // пункт чужого мода упал на вопросе: не показываем
            }
        }
        if (works.repka.rysmap.client.ServerRules.inTeam()) {
            // свой пункт пинга (Т2); RYSTeams может заменить его своим, зарегистрировав тот же id rysmap:ping
            boolean own = MapApi.menus().stream().anyMatch(i -> i.id().equals(PING_ITEM));
            if (!own) items.add(MapApi.MenuItem.builder(PING_ITEM, Component.translatable("rysmap.menu.ping"))
                .icon(Icons.Shape.BELL).order(11).group(MapApi.PING_GROUP).run(sp -> works.repka.rysmap.client.ServerRules.ping(sp.dimension(), sp.x(), sp.y(), sp.z())).build());
        }
        if (works.repka.rysmap.client.ServerRules.teleportAllowed()) {
            items.add(MapApi.MenuItem.builder(TELEPORT_ITEM, Component.translatable("rysmap.menu.teleport"))
                .icon(Icons.Shape.TELEPORT).order(900).run(s -> teleport(s.dimension(), s.x(), s.z())).build());
        }
        items.add(MapApi.MenuItem.builder(ResourceLocation.fromNamespaceAndPath("rysmap", "export_view"), Component.translatable("rysmap.menu.export"))
            .icon(Icons.Shape.SAVE).order(990).run(s -> exportPng(false)).build());
        items.add(MapApi.MenuItem.builder(ResourceLocation.fromNamespaceAndPath("rysmap", "copy"), Component.translatable("rysmap.menu.copy"))
            .icon(Icons.Shape.COPY).order(1000).run(s -> Minecraft.getInstance().keyboardHandler.setClipboard(s.x() + " " + s.y() + " " + s.z())).build());
        // серый «Дом здесь» говорит, почему он серый
        java.util.Map<ResourceLocation, String> hints = works.repka.rysmap.client.PlacesLayer.homeInReach(spot) ? java.util.Map.of()
            : java.util.Map.of(works.repka.rysmap.client.PlacesLayer.HOME_HERE,
                Component.translatable("rysmap.menu.home_here.near", works.repka.rysmap.places.HomeReach.NEAR).getString());
        menu = buildMenu(x, y, spot, items, null, hints);
    }

    /** Печатают в поиске, в окне точки или в поле чужой вкладки. */
    @Override
    protected boolean typing() {
        if (dialog != null) return false;
        if (anyFieldFocused()) return true;
        MapApi.Tab current = tab;
        return current != null && settings == null && editor == null && safe(current::typing, false);
    }

    @Override
    protected boolean onKey(int key, int scan, int modifiers) {
        if (dialog != null) return dialog.keyPressed(key);
        if (search.key(key, scan, modifiers, this)) return true;
        if (key == GLFW.GLFW_KEY_SLASH && editor == null && (tab == null || settings != null || !anyFieldFocused())) {
            search.focus(true);
            setFocused(search.field);
            skipSlash = true;
            return true;
        }
        if (settings != null) {
            if (settings.keyPressed(key)) return true;
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                closeSettings();
                return true;
            }
            if (ClientEntry.OPEN.matches(key, scan)) {
                onClose();
                return true;
            }
            return true;
        }
        if (editor != null) {
            if (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER) {
                submitEditor();
                return true;
            }
            if (key == GLFW.GLFW_KEY_ESCAPE) {
                closeEditor();
                return true;
            }
            if (key == GLFW.GLFW_KEY_TAB) {
                editor.tab(this, hasShiftDown());
                return true;
            }
            for (works.repka.ryscore.ui.Field f : editor.fields()) {
                if (f.isFocused()) {
                    f.keyPressed(key, scan, modifiers);
                    return true;
                }
            }
        }
        if (tab != null) {
            MapApi.Tab current = tab;
            if (safe(() -> current.key(key, scan, modifiers), false)) return true;
            if (ClientEntry.OPEN.matches(key, scan)) {
                onClose();
                return true;
            }
            return super.onKey(key, scan, modifiers);
        }
        MapApi.ModeView view = modeView;
        if (view != null && safe(() -> view.key(key, scan, modifiers), false)) return true;
        if (dimDrop.keyPressed(key)) return true;
        if (key == GLFW.GLFW_KEY_ESCAPE && modeView != null && selected == null && menu == null) {
            setMode(null);
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && panelMarker != null) {
            panelMarker = null;
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && selected != null) {
            selected = null;
            return true;
        }
        if (key == GLFW.GLFW_KEY_ESCAPE && menu != null) {
            menu = null;
            return true;
        }
        if (key == GLFW.GLFW_KEY_SPACE) {
            toPlayer();
            return true;
        }
        if (ClientEntry.TELEPORT.matches(key, scan) && menu == null && Kit.over(lastMx, lastMy, cx0, cy0, visibleRight() - cx0, ch) && !overTools(lastMx, lastMy)) {
            teleport(dimension, (int) Math.floor(blockX(lastMx)), (int) Math.floor(blockZ(lastMy)));
            return true;
        }
        if (ClientEntry.OPEN.matches(key, scan)) {
            onClose();
            return true;
        }
        return super.onKey(key, scan, modifiers);
    }

    @Override
    protected boolean onChar(char c, int modifiers) {
        if (skipSlash && c == '/') {
            skipSlash = false;
            return true;
        }
        skipSlash = false;
        if (search.chars(c, modifiers)) return true;
        if (tab != null && settings == null) {
            MapApi.Tab current = tab;
            if (safe(() -> current.charTyped(c, modifiers), false)) return true;
        }
        return super.onChar(c, modifiers);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
