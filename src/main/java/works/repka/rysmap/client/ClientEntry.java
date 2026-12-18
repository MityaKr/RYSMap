package works.repka.rysmap.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import org.jetbrains.annotations.Nullable;
import org.lwjgl.glfw.GLFW;
import works.repka.ryscore.dock.DockButton;
import works.repka.ryscore.ui.Icons;
import works.repka.rysmap.RYSMap;
import works.repka.rysmap.hud.Minimap;
import works.repka.rysmap.layer.Layers;
import works.repka.rysmap.screen.MapScreen;
import works.repka.ryscore.map.MapApi;
import works.repka.ryscore.theme.Theme;
import works.repka.ryscore.theme.ThemeManager;
import works.repka.rysmap.api.MapApiImpl;
import works.repka.rysmap.compat.SablePlots;
import works.repka.rysmap.tile.ColorTable;
import works.repka.rysmap.world.MapStore;

/** Клиентская часть: сессия карты на вход в мир, события чанков, тик, кадр, строка F3, реализация {@link MapApi}. */
public final class ClientEntry {
    public static final String CATEGORY = "key.categories.rysmap";
    /** Окно карты: M, как у FTB Chunks (в RepYS на M ещё магнит EnderIO, план 12, «Клавиши»). */
    public static final KeyMapping OPEN = new KeyMapping("key.rysmap.open", KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_M, CATEGORY);
    public static final KeyMapping ZOOM_IN = new KeyMapping("key.rysmap.zoom_in", KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_EQUAL, CATEGORY);
    /** Окно новой точки (макет 09): по умолчанию без клавиши, в RepYS J занята Mekanism (план 12, «Клавиши»). */
    public static final KeyMapping NEW_POINT = new KeyMapping("key.rysmap.new_point", KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY);
    /** Держать: подписи всех точек рядом раскрыты (решение автора 18.11: по умолчанию без клавиши, обычно `). */
    public static final KeyMapping SHOW_POINTS = new KeyMapping("key.rysmap.show_points", KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM, InputConstants.UNKNOWN.getValue(), CATEGORY);
    /** Телепорт туда, где курсор, в окне карты (этап М8): T, только над картой, поэтому с чатом не спорит. */
    public static final KeyMapping TELEPORT = new KeyMapping("key.rysmap.teleport", KeyConflictContext.GUI, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_T, CATEGORY);
    public static final KeyMapping ZOOM_OUT = new KeyMapping("key.rysmap.zoom_out", KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_MINUS, CATEGORY);
    private static @Nullable MapSession session;
    private static ClientConfig config = new ClientConfig();
    /** Что прислал сервер в MapHello этого входа: UUID мира и старый id FTB. */
    private static java.util.@Nullable UUID helloWorld;
    private static String helloFtb = "";
    private static boolean migrationStarted;
    /** Сервер с RYSMap: карта ждёт MapHello столько, потом открывается по адресу (или по keys.json). */
    static final long HELLO_WAIT_MS = 15_000;
    /** Когда начали ждать MapHello (мс), 0 не ждём. */
    private static long helloWaitSince;
    /** Сессия открылась позже, чем загрузились чанки: их надо поставить в очередь заново. */
    private static boolean requeuePending;

    private ClientEntry() {}

    public static void init(IEventBus modBus, ModContainer container) {
        config = ClientConfig.load();
        SablePlots.setActive(ModList.get().isLoaded("sable"));
        MapApi.provide(new MapApiImpl());
        works.repka.rysmap.point.PointsLayer.register();
        PlacesLayer.register();
        MapApi.get().layer(new SlimeLayer());
        OverlayLayers.register();
        PlaceActions.register();
        works.repka.rysmap.hud.Entities.register();
        PingsLayer.register();
        works.repka.rysmap.compat.Waystones.init();
        works.repka.ryscore.world.Labels.provide();
        works.repka.ryscore.migrate.Migrations.register(new works.repka.rysmap.migrate.FtbMapStep());
        modBus.addListener((RegisterKeyMappingsEvent e) -> {
            e.register(OPEN);
            e.register(ZOOM_IN);
            e.register(ZOOM_OUT);
            e.register(NEW_POINT);
            e.register(SHOW_POINTS);
            e.register(TELEPORT);
        });
        modBus.addListener((RegisterGuiLayersEvent e) -> {
            e.registerBelow(VanillaGuiLayers.CHAT, ResourceLocation.fromNamespaceAndPath(RYSMap.MODID, "minimap"), Minimap::render);
            // подписи точек в мире: под прицелом и остальным HUD
            e.registerAbove(VanillaGuiLayers.CAMERA_OVERLAYS, ResourceLocation.fromNamespaceAndPath(RYSMap.MODID, "world_labels"), works.repka.rysmap.hud.WorldLabels::render);
        });
        modBus.addListener((FMLClientSetupEvent e) -> e.enqueueWork(() -> DockButton.builder("rysmap_map")
            .label(Component.translatable("rysmap.dock")).description(() -> Component.translatable("rysmap.dock.description"))
            .tile(0xFF4FA3D9).icon(Icons.Shape.MAP).key(OPEN).order(20).replacesFtb("ftbchunks_chunks").action(MapScreen::open).register()));
        modBus.addListener((RegisterClientReloadListenersEvent e) ->
            e.registerReloadListener((ResourceManagerReloadListener) resources -> ColorTable.INSTANCE.invalidate()));
        var bus = NeoForge.EVENT_BUS;
        bus.addListener((ClientPlayerNetworkEvent.LoggingIn e) -> {
            if (e.getPlayer().level() instanceof ClientLevel level) ensure(level);
        });
        bus.addListener((ClientPlayerNetworkEvent.Clone e) -> {
            if (e.getNewPlayer().level() instanceof ClientLevel level) ensure(level);
        });
        bus.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> close());
        bus.addListener(net.neoforged.neoforge.client.event.ClientChatReceivedEvent.class, works.repka.rysmap.point.ChatPoint::onChat);
        bus.addListener(net.neoforged.neoforge.client.event.RegisterClientCommandsEvent.class, works.repka.rysmap.point.ChatPoint::register);
        bus.addListener((ChunkEvent.Load e) -> {
            if (e.getLevel() instanceof ClientLevel level) {
                MapSession s = ensure(level);
                if (s != null) s.chunkLoaded(e.getChunk().getPos().x, e.getChunk().getPos().z);
            }
        });
        bus.addListener((ChunkEvent.Unload e) -> {
            if (session != null && e.getLevel() instanceof ClientLevel) session.chunkUnloaded(e.getChunk().getPos().x, e.getChunk().getPos().z);
        });
        bus.addListener((ClientTickEvent.Post e) -> {
            Minecraft mc = Minecraft.getInstance();
            if (session != null && mc.level == null) {
                close();
                return;
            }
            // карта ещё ждёт MapHello: каждый тик проверить, не пора ли открыть её без него
            if (session == null && mc.level != null && mc.player != null) ensure(mc.level);
            if (session != null && mc.level != null) {
                ensure(mc.level);
                session.tick(mc);
                while (OPEN.consumeClick()) if (mc.screen == null) MapScreen.open();
                while (NEW_POINT.consumeClick()) if (mc.screen == null) works.repka.rysmap.screen.QuickPointScreen.open();
                while (ZOOM_IN.consumeClick()) Minimap.zoom(1);
                while (ZOOM_OUT.consumeClick()) Minimap.zoom(-1);
                if (session.ticksAlive() % 20 == 0) works.repka.rysmap.screen.WhatsNewScreen.maybeShow(mc);
            }
        });
        bus.addListener((net.neoforged.neoforge.client.event.ScreenEvent.Opening e) -> {
            if (e.getNewScreen() instanceof net.minecraft.client.gui.screens.DeathScreen && !(e.getCurrentScreen() instanceof net.minecraft.client.gui.screens.DeathScreen))
                works.repka.rysmap.point.PointsLayer.died();
        });
        bus.addListener(net.neoforged.neoforge.client.event.RenderLevelStageEvent.class, works.repka.rysmap.hud.WorldLabels::capture);
        bus.addListener((RenderFrameEvent.Pre e) -> {
            if (session != null) {
                session.frame();
                works.repka.rysmap.hud.MobHeads.frame();
            }
        });
        bus.addListener((CustomizeGuiOverlayEvent.DebugText e) -> {
            if (session != null && Minecraft.getInstance().getDebugOverlay().showDebugScreen()) e.getRight().add(session.debugLine());
        });
    }

    /**
     * Сессия текущего мира; создаётся при первом событии мира, измерение сверяется при каждом вызове. {@code null},
     * пока папка мира неизвестна: сервер с RYSMap ещё не прислал MapHello (не дольше {@link #HELLO_WAIT_MS}).
     */
    private static @Nullable MapSession ensure(ClientLevel level) {
        Minecraft mc = Minecraft.getInstance();
        if (session == null) {
            works.repka.rysmap.world.WorldKey key = openKey(mc);
            if (key == null) return null;
            ColorTable.INSTANCE.setUnknown(unknownColor());
            session = new MapSession(new MapStore(maps(), key), config);
            requeuePending = true;
        }
        MapSession s = session;
        String dim = level.dimension().location().toString();
        if (!dim.equals(s.dimension())) {
            ColorTable.INSTANCE.biomes(level.registryAccess());
            s.enterDimension(level);
        }
        if (requeuePending && mc.player != null && mc.level == level) {
            requeuePending = false;
            s.requeueLoaded(level, mc.player.getBlockX() >> 4, mc.player.getBlockZ() >> 4, mc.options.getEffectiveRenderDistance() + 1);
        }
        return s;
    }

    /**
     * Папка карты для входа, или {@code null}, если её ещё рано выбирать. Порядок: UUID из MapHello; в одиночной игре
     * UUID встроенного сервера (известен с его запуска); сервер с каналом RYSMap ждёт MapHello; иначе адрес или
     * сохранение (для сервера ещё {@code keys.json}). Папку другого мира вслепую не открываем: имя сохранения у
     * нового мира бывает таким же, как у удалённого.
     */
    private static works.repka.rysmap.world.@Nullable WorldKey openKey(Minecraft mc) {
        java.util.UUID world = helloWorld;
        if (world == null && mc.getSingleplayerServer() != null)
            world = works.repka.rysmap.server.MapServer.startedWorldId(mc.getSingleplayerServer());
        if (world != null) {
            helloWaitSince = 0;
            works.repka.rysmap.world.WorldKey key = MapSession.keyFor(mc, world);
            adoptLegacy(mc, key);
            return key;
        }
        var conn = mc.getConnection();
        if (conn != null && conn.hasChannel(works.repka.rysmap.net.MapNet.Hello.TYPE)) {
            long now = System.currentTimeMillis();
            if (helloWaitSince == 0) helloWaitSince = now;
            if (now - helloWaitSince < HELLO_WAIT_MS) return null;
            RYSMap.LOG.warn("[rysmap] no MapHello in {} s, the map opens by address", HELLO_WAIT_MS / 1000);
        }
        helloWaitSince = 0;
        return MapSession.keyFor(mc, null);
    }

    /**
     * Папки {@code w-<uuid>} ещё нет: забрать карту этого мира, сделанную без серверной части, под ключом адреса или
     * сохранения (и прежним ключом до 0.2.22). Папку сохранения берём, только если она этого мира: то же имя и
     * заведена не раньше самого сохранения ({@link MapStore#legacyFits}).
     */
    private static void adoptLegacy(Minecraft mc, works.repka.rysmap.world.WorldKey want) {
        java.nio.file.Path maps = maps();
        if (java.nio.file.Files.exists(maps.resolve(want.id()))) return;
        var sp = mc.getSingleplayerServer();
        for (works.repka.rysmap.world.WorldKey from : MapSession.fallbackKeys(mc)) {
            java.nio.file.Path dir = maps.resolve(from.id());
            if (!java.nio.file.Files.isDirectory(dir)) continue;
            if (sp != null) {
                java.nio.file.Path save = sp.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).toAbsolutePath().normalize();
                if (!MapStore.legacyFits(dir, want.name(), createdSeconds(save), 120)) {
                    RYSMap.LOG.info("[rysmap] old map folder {} is not of this world, left as is", from.id());
                    continue;
                }
            }
            try {
                RYSMap.LOG.info("[rysmap] world key {} → {}: {}", from.id(), want.id(), MapStore.adopt(maps, from, want));
            } catch (java.io.IOException e) {
                RYSMap.LOG.warn("[rysmap] map folder did not move to {}: {}", want.id(), e.toString());
            }
            return;
        }
    }

    /** Когда создана папка сохранения, секунды; 0, если система не знает. */
    private static long createdSeconds(java.nio.file.Path dir) {
        try {
            return java.nio.file.Files.readAttributes(dir, java.nio.file.attribute.BasicFileAttributes.class).creationTime().toMillis() / 1000;
        } catch (java.io.IOException | RuntimeException e) {
            return 0;
        }
    }

    private static java.nio.file.Path maps() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("rysmap");
    }

    /**
     * MapHello от сервера: папка карты встаёт на UUID мира. Если сессия уже открыта под старым ключом (адрес или имя
     * сохранения), она закрывается, её папка переезжает на новый ключ, новая сессия снова берёт загруженные чанки.
     * Затем, если сервер знает старый id FTB, запускается шаг переезда {@code map} (флаг и отметку проверяет ядро).
     */
    public static void hello(java.util.UUID world, String ftbId) {
        helloWorld = world;
        helloFtb = ftbId == null ? "" : ftbId;
        Minecraft mc = Minecraft.getInstance();
        RYSMap.LOG.info("[rysmap] MapHello: world {}, FTB id {}", world, helloFtb.isEmpty() ? "none" : helloFtb);
        if (mc.level == null) return;
        works.repka.rysmap.world.WorldKey want0 = MapSession.keyFor(mc, world);
        // keys.json только для сетевой игры: в одиночной UUID даёт встроенный сервер
        if (mc.getSingleplayerServer() == null) {
            try {
                MapStore.remember(maps(), MapSession.fallbackKey(mc).id(), want0.id());
            } catch (java.io.IOException e) {
                RYSMap.LOG.warn("[rysmap] keys.json was not saved: {}", e.toString());
            }
        }
        MapSession s = session;
        if (s == null) {
            ensure(mc.level);
        } else {
            works.repka.rysmap.world.WorldKey want = MapSession.keyFor(mc, world);
            if (!s.store.key().id().equals(want.id())) rekey(mc, s, want);
        }
        startMigration(mc);
    }

    private static void rekey(Minecraft mc, MapSession old, works.repka.rysmap.world.WorldKey want) {
        session = null;
        old.close();
        works.repka.rysmap.world.WorldKey key = want;
        try {
            // старая папка по UUID (из keys.json) это другой мир: adopt её не трогает, новый мир получает свою
            RYSMap.LOG.info("[rysmap] world key {} → {}: {}", old.store.key().id(), want.id(), MapStore.adopt(maps(), old.store.key(), want));
            if (MapStore.isWorldId(old.store.key().id())) adoptLegacy(mc, want);
        } catch (java.io.IOException e) {
            // папка занята или нет прав: карта остаётся в старой папке, попытка повторится при следующем входе
            RYSMap.LOG.warn("[rysmap] map folder did not move to {}: {}", want.id(), e.toString());
            key = new works.repka.rysmap.world.WorldKey(old.store.key().id(), want.name());
        }
        session = new MapSession(new MapStore(maps(), key), config);
        if (mc.level != null && mc.player != null) {
            session.enterDimension(mc.level);
            session.requeueLoaded(mc.level, mc.player.getBlockX() >> 4, mc.player.getBlockZ() >> 4, mc.options.getEffectiveRenderDistance() + 1);
        }
    }

    private static void startMigration(Minecraft mc) {
        MapSession s = session;
        if (migrationStarted || helloFtb.isEmpty() || s == null || mc.player == null) return;
        migrationStarted = true;
        works.repka.rysmap.migrate.FtbMapStep.host(new FtbHost(s, mc.player.level().dimension().location().toString(),
            mc.player.getBlockX(), mc.player.getBlockZ(), config.noMapDimensions));
        works.repka.ryscore.migrate.Migrations.runClient(mc.gameDirectory.toPath(), s.store.root(),
                java.util.Map.of(works.repka.rysmap.migrate.FtbMapStep.VALUE_FTB_ID, helloFtb))
            .whenComplete((r, t) -> {
                if (t != null) RYSMap.LOG.warn("[rysmap] FTB map migration did not start", t);
            });
    }

    private static void close() {
        MapSession s = session;
        session = null;
        helloWorld = null;
        helloFtb = "";
        migrationStarted = false;
        helloWaitSince = 0;
        requeuePending = false;
        works.repka.rysmap.migrate.FtbMapStep.host(null);
        if (s != null) s.close();
        Layers.clear();
        ServerRules.reset();
        PlacesClient.reset();
        SlimeLayer.clear();
        PingsLayer.clear();
        ServerMarksLayer.clear();
        works.repka.rysmap.compat.Waystones.clear();
        works.repka.rysmap.hud.MobHeads.clear();
        if (MapApi.get() instanceof MapApiImpl api) api.track(null);
    }

    public static @Nullable MapSession session() {
        return session;
    }

    public static ClientConfig config() {
        return config;
    }

    /**
     * Цвет неизвестного блока: токен {@code map.unknown} темы slate (полотно тёмное в любой теме). В ядре 1.11 его
     * запасной равен {@code map.bg}, и блок сливался с неразведанным фоном; тогда берётся смесь {@code map.bg} и
     * {@code text.muted} той же темы: серо-синий, заметный и на фоне, и среди травы. Пекарь добавляет редкую штриховку.
     */
    static int unknownColor() {
        Theme slate = null;
        for (Theme t : ThemeManager.all()) if (t.id.equals("ryscore:slate")) slate = t;
        Theme t = slate != null ? slate : ThemeManager.get();
        int unknown = t.c("map.unknown") | 0xFF000000, bg = t.c("map.bg") | 0xFF000000;
        if (distance(unknown, bg) < 48) unknown = works.repka.ryscore.ui.Draw.mix(bg, t.c("text.muted") | 0xFF000000, 0.45f) | 0xFF000000;
        return unknown;
    }

    private static int distance(int a, int b) {
        return Math.abs(((a >> 16) & 0xFF) - ((b >> 16) & 0xFF)) + Math.abs(((a >> 8) & 0xFF) - ((b >> 8) & 0xFF)) + Math.abs((a & 0xFF) - (b & 0xFF));
    }

    /** Из перехвата правок блоков. */
    public static void blockChanged(ClientLevel level, BlockPos pos) {
        MapSession s = session;
        if (s != null && level.dimension().location().toString().equals(s.dimension())) s.blockChanged(level, pos);
    }
}
