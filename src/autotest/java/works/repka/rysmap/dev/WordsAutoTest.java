package works.repka.rysmap.dev;

import static works.repka.rysmap.dev.MapAutoTest.check;
import static works.repka.rysmap.dev.MapAutoTest.mc;
import static works.repka.rysmap.dev.MapAutoTest.session;
import static works.repka.rysmap.dev.MapAutoTest.shot;
import static works.repka.rysmap.dev.MapAutoTest.step;
import static works.repka.rysmap.dev.MapAutoTest.when;

import java.lang.reflect.Field;
import java.util.List;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.neoforged.fml.ModList;
import works.repka.ryscore.map.MapApi;
import works.repka.ryscore.ui.Kit;
import works.repka.ryscore.ui.UiScale;
import works.repka.rysmap.RYSMap;
import works.repka.rysmap.client.PlacesClient;
import works.repka.rysmap.client.ServerRules;
import works.repka.rysmap.places.PlaceRules;
import works.repka.rysmap.screen.MapScreen;

/**
 * Слова и мелочи второго прохода 24.12 ({@code gradlew runAutotest -Pheap=3G --offline -Pautotest=words}): панель дома
 * рядом и вдали, слой «Земля» и режим «Занять» RYSClaims (его jar на время прогона кладётся в {@code run/mods}; без него
 * эти шаги пропускаются), подсказка значка «i», настройки «Сервер» и таблица телепортов со стрелками. Всё снимается
 * по-русски и по-английски; стрелки и щелчки по ячейке проверяются нажатиями.
 */
final class WordsAutoTest {
    private static final ResourceLocation MODE = ResourceLocation.fromNamespaceAndPath("rysclaims", "claims");
    private static int baseX, baseZ;

    private WordsAutoTest() {}

    private static MapScreen screen() {
        return (MapScreen) mc().screen;
    }

    private static void cmd(String c) {
        mc().player.connection.sendCommand(c);
    }

    private static int num(Object o, String field) {
        try {
            Field f = o.getClass().getDeclaredField(field);
            f.setAccessible(true);
            return f.getInt(o);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Мышь в единицах окна семьи: настоящая до скрытого окна не доходит. */
    private static void mouse(double x, double y) {
        double k = UiScale.pixels() * mc().getWindow().getScreenWidth() / mc().getWindow().getWidth();
        try {
            for (String[] p : new String[][]{{"xpos", Double.toString(x * k)}, {"ypos", Double.toString(y * k)}}) {
                Field f = net.minecraft.client.MouseHandler.class.getDeclaredField(p[0]);
                f.setAccessible(true);
                f.setDouble(mc().mouseHandler, Double.parseDouble(p[1]));
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static double gui(double v) {
        return UiScale.toGui(v);
    }

    private static void press(double x, double y, int button) {
        Screen s = mc().screen;
        s.mouseClicked(gui(x), gui(y), button);
        s.mouseReleased(gui(x), gui(y), button);
    }

    private static void drag(double x0, double y0, double x1, double y1) {
        Screen s = mc().screen;
        s.mouseClicked(gui(x0), gui(y0), 0);
        s.mouseDragged(gui(x1), gui(y1), 0, gui(x1 - x0), gui(y1 - y0));
        s.mouseReleased(gui(x1), gui(y1), 0);
    }

    /** Первая ячейка таблицы телепортов (строка «Дом», столбец «Кто»): {x, y, w}. */
    private static int[] whoCell() {
        try {
            Field f = MapScreen.class.getDeclaredField("hits");
            f.setAccessible(true);
            Field l = Kit.Hits.class.getDeclaredField("hits");
            l.setAccessible(true);
            for (Object h : (List<?>) l.get(f.get(screen()))) if (num(h, "w") == 66 && num(h, "h") == 14) return new int[]{num(h, "x"), num(h, "y"), 66};
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
        return null;
    }

    private static PlaceRules.Who who() {
        return PlacesClient.data().rules.row(PlaceRules.Fn.HOME).who;
    }

    private static void click(String name, double dx, int button, PlaceRules.Who want) {
        step("cell " + name, () -> {
            int[] c = whoCell();
            check("ячейка «Кто» нашлась", c != null);
            if (c != null) press(c[0] + dx, c[1] + 7, button);
        }, 15);
        step("cell " + name + " check", () -> check("ячейка, " + name + ": " + who(), who() == want), 1);
    }

    private static void language(String code) {
        step("lang " + code, () -> {
            mc().setScreen(null);
            mc().options.languageCode = code;
            mc().getLanguageManager().setSelected(code);
            mc().reloadResourcePacks();
        }, 20);
        when("lang loaded " + code, () -> mc().getOverlay() == null, () -> {}, 20);
    }

    static void build() {
        MapAutoTest.prefix = "words";
        boolean claims = ModList.get().isLoaded("rysclaims");
        step("title", () -> {
            mc().options.pauseOnLostFocus = false;
            mc().options.onboardAccessibility = false;
            mc().options.guiScale().set(2);
            mc().options.tutorialStep = net.minecraft.client.tutorial.TutorialSteps.NONE;
            mc().getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
            mc().options.getSoundSourceOptionInstance(SoundSource.MASTER).set(0.0);
            mc().resizeDisplay();
            if (!(mc().screen instanceof TitleScreen)) mc().setScreen(new TitleScreen());
        }, 30);
        step("world", () -> {
            MapAutoTest.world = "rysmap_words_" + Long.toHexString(System.currentTimeMillis());
            LevelSettings settings = new LevelSettings(MapAutoTest.world, GameType.CREATIVE, false, Difficulty.PEACEFUL, true, new GameRules(), WorldDataConfiguration.DEFAULT);
            mc().createWorldOpenFlows().createFreshLevel(MapAutoTest.world, settings, new WorldOptions(42L, true, false),
                r -> r.registryOrThrow(Registries.WORLD_PRESET).getHolderOrThrow(WorldPresets.NORMAL).value().createWorldDimensions(), mc().screen);
        }, 10);
        when("joined", () -> mc().player != null && mc().level != null && mc().screen == null && session() != null, () -> {
            cmd("gamerule doDaylightCycle false");
            cmd("time set noon");
        }, 40);
        when("places arrived", () -> PlacesClient.data().present, () -> {}, 2);
        when("settled", MapAutoTest::settled, () -> {
            baseX = mc().player.getBlockX();
            baseZ = mc().player.getBlockZ();
            cmd("sethome");
        }, 30);
        for (String code : new String[]{"ru_ru", "en_us"}) {
            if (code.equals("en_us")) language(code);
            step("near", () -> {
                cmd(String.format("tp @s %d ~ %d", baseX, baseZ));
                mc().player.getAbilities().flying = true;
                mc().player.onUpdateAbilities();
            }, 30);
            step("home near", () -> {
                MapScreen.open();
                screen().setZoom(2);
            }, 20);
            step("home near panel", () -> check("панель дома рядом", screen().placePanelForTest(home())), 20);
            shot("home_near_" + code);
            step("far", () -> {
                mc().setScreen(null);
                cmd(String.format("tp @s %d ~ %d", baseX + 150, baseZ + 20));
            }, 60);
            step("home far", MapScreen::open, 20);
            step("home far panel", () -> check("панель дома вдали", screen().placePanelForTest(home())), 20);
            shot("home_far_" + code);
            if (claims) {
                // плитка слоя земли: шестая в первом ряду, имя слоя в подсказке
                step("layer tile", () -> mouse(num(screen(), "wx") + 105, num(screen(), "wy") + 54), 10);
                shot("layer_" + code);
            }
            if (claims) claims(code);
            step("settings", () -> {
                if (mc().screen == null) MapScreen.open();
                screen().settingsForTest();
                screen().settingsTabForTest("server");
                mouse(2, 2);
            }, 20);
            players(1);
            shot("settings_server_" + code);
            players(3);
            shot("settings_server_all_" + code);
            players(1);
            step("places tab", () -> screen().settingsTabForTest("places"), 15);
            shot("settings_places_" + code);
            if (code.equals("ru_ru")) {
                // порядок значений: Все, Модераторы, Операторы, Выключено
                click("правая стрелка", 61, 0, PlaceRules.Who.MODERATORS);
                click("щелчок посередине", 33, 0, PlaceRules.Who.OPERATORS);
                click("левая стрелка", 5, 0, PlaceRules.Who.MODERATORS);
                click("правая кнопка мыши", 33, 1, PlaceRules.Who.ALL);
                click("левая стрелка по кругу", 5, 0, PlaceRules.Who.OFF);
                step("cell hover", () -> {
                    int[] c = whoCell();
                    if (c != null) mouse(c[0] + 5, c[1] + 7);
                }, 5);
                shot("settings_places_off");
                click("правая стрелка по кругу", 61, 0, PlaceRules.Who.ALL);
            }
            step("moderators", () -> {
                mouse(2, 2);
                int[] c = whoCell();
                if (c != null) press(c[0] + 61, c[1] + 7, 0);
            }, 15);
            shot("settings_places_moderators_" + code);
            click("левая стрелка назад", 5, 0, PlaceRules.Who.ALL);
            step("theme", () -> works.repka.ryscore.theme.ThemeManager.select("ryscore:vanilla"), 10);
            shot("settings_places_vanilla_" + code);
            step("theme back", () -> works.repka.ryscore.theme.ThemeManager.select("ryscore:slate"), 5);
            step("scroll", () -> screen().settingsScrollForTest(1000), 10);
            shot("settings_places_bottom_" + code);
            step("close", () -> mc().setScreen(null), 5);
        }
        language("ru_ru");
        step("finish", () -> {
            RYSMap.LOG.info(MapAutoTest.failures == 0 ? "[autotest] PASS" : "[autotest] FAILED: {}", MapAutoTest.failures);
            mc().stop();
        }, 0);
    }

    private static String home() {
        return Component.translatable("rysmap.place.home").getString();
    }

    private static void players(int mode) {
        step("players " + mode, () -> {
            var r = ServerRules.rules();
            ServerRules.setRules(r.teleport(), r.pause(), r.minimap(), r.caves(), mode, r.mobs());
        }, 20);
    }

    /** Свободная земля в «Обзоре», режим «Занять» пустой, со значком «i» и с выделением, своё окно земли. */
    private static void claims(String code) {
        step("free land", () -> {
            screen().clearSelectionForTest();
            mouse(num(screen(), "cx0") + num(screen(), "cw") / 2.0 + 40, num(screen(), "cy0") + num(screen(), "ch") / 2.0 + 40);
        }, 40);
        shot("free_tip_" + code);
        step("mode", () -> {
            mouse(2, 2);
            MapApi.get().openMode(MODE, null);
        }, 40);
        shot("mode_" + code);
        step("mode i", () -> {
            float w = Kit.capsWidth(Component.translatable("rysclaims.panel.selected").getString(), 11, 0.44f);
            mouse(num(screen(), "wx") + num(screen(), "ww") - 180 + 9 + Math.round(w) + 3 + 3, num(screen(), "cy0") + 9 + 32 + 22 + 24 + 34 + 3);
        }, 10);
        shot("mode_i_" + code);
        step("mode select", () -> {
            double x = num(screen(), "cx0") + 120, y = num(screen(), "cy0") + 120;
            drag(x, y, x + 40, y + 40);
            mouse(2, 2);
        }, 15);
        shot("mode_selected_" + code);
        step("window", () -> {
            try {
                Class<?> land = Class.forName("works.repka.rysclaims.client.LandScreen");
                land.getMethod("reset").invoke(null);
                mc().setScreen((Screen) land.getMethod("window", ResourceKey.class, double.class, double.class)
                    .invoke(null, mc().level.dimension(), mc().player.getX(), mc().player.getZ()));
            } catch (ReflectiveOperationException e) {
                check("своё окно земли: " + e, false);
            }
        }, 30);
        step("window i", () -> {
            float w = Kit.capsWidth(Component.translatable("rysclaims.panel.selected").getString(), 11, 0.44f);
            int sw = mc().screen.width, sh = mc().screen.height, ww = Math.min(600, sw - 16), wh = Math.min(364, sh - 16);
            mouse((sw - ww) / 2 + ww - 180 + 9 + Math.round(w) + 3 + 3, (sh - wh) / 2 + 28 + 9 + 32 + 22 + 24 + 34 + 3);
        }, 10);
        shot("window_i_" + code);
        step("window close", () -> {
            mc().setScreen(null);
            mouse(2, 2);
        }, 5);
    }
}
