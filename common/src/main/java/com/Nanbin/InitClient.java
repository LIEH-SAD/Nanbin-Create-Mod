package com.Nanbin;

import com.Nanbin.client.ClientData.NanbinClientConfig;
import com.Nanbin.client.CRTRailwaySignEditor.legacy.CRTSignRegistry;
import com.Nanbin.client.Drawing.RouteMapOverride;
import com.Nanbin.client.FiltersGroup.FiltersGroup;
import com.Nanbin.client.FiltersGroup.FiltersMenu;
import com.Nanbin.client.JavaScriptSupport.CRTJsSignLoader;
import com.Nanbin.client.JavaScriptSupport.JSSignConfig;
import com.Nanbin.client.JavaScriptSupport.JSSignLoader;
import com.Nanbin.client.Registry.BlockColor;
import com.Nanbin.client.Registry.BlockEntityRender;
import com.Nanbin.client.Registry.RenderLayerReg;
import com.Nanbin.InterfaceClass.CRTSignPaddingConfig;
import com.Nanbin.packet.PacketOpenScreen;
import dev.architectury.event.events.client.ClientTickEvent;
import net.minecraft.client.MinecraftClient;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.LinkedHashMap;
import java.util.Map;

public class InitClient {
    private static final Logger LOGGER = LogManager.getLogger("Nanbin Create Mod");

    public static void init() {
        logBuildBanner();
        initRendering();
        initMenuAndRenderLayers();
    }

    /**
     * 打印构建横幅：跨机器排查「导视牌渲染不出来」时，第一眼就能确认装的到底是哪个构建。
     *
     * <p>旧构建（{@code 3.1.261001} 等）里 {@code BlockEntityCRTRailwaySign} 根本没有
     * {@code signLayout} 字段，整牌布局数据会被完全忽略，表现为「只有黑框白底、没有文字图标」，
     * 而且日志里毫无痕迹——这里必须显式打出构建信息与「是否支持整牌布局」的能力标记。</p>
     */
    private static void logBuildBanner() {
        LOGGER.info("Nanbin {} | MTR {} | CRT whole-sign layout rendering: {} (build {})",
                Init.FINAL_VERSION,
                Init.DESIGNED_MTR_VERSION,
                "enabled (CRTSignLayoutPainter + JSSignTextureBaker)",
                Init.CRT_LAYOUT_BUILD);
    }
    public static void initRendering() {
        // 客户端注册 S2C 包接收器

        Map<String, Runnable> ClientinitSteps = new LinkedHashMap<>();

        ClientinitSteps.put("PacketOpenScreen", PacketOpenScreen::registerClientReceivers);
        ClientinitSteps.put("BlockEntityRender", BlockEntityRender::init);
        ClientinitSteps.put("BlockColor", BlockColor::init);
        // 自定义导视标志：来源用 CRTSignLoaderMixin 钩 MTR4 的资源重载，MTR3 直接用 CustomResources.registerReloadListener
        ClientinitSteps.put("CRTSignRegistry", CRTSignRegistry::register);
        // CRT 元素默认内边距（signs.json 的 defaults / signs[].padding），随资源重载刷新
        ClientinitSteps.put("CRTSignPaddingConfig", CRTSignPaddingConfig::register);
        // 资源包字体覆盖：资源重载时清空字体/文字贴图缓存（F3+T 后新字体生效）。
        // 注意：这里只注册回调；不能在初始化阶段触碰 CustomFontTextureCache ——
        // 该类初始化会建 GL 兜底纹理，渲染上下文就绪前调用 GL 会直接崩溃（lwjgl_opengl）。
        ClientinitSteps.put("FontReload", InitClient::registerFontReloadListener);
        // JS 指示牌配置：必须在资源重载时加载（客户端初始化阶段 MinecraftClient 尚未创建）
        ClientinitSteps.put("JSSignLoader", JSSignLoader::register);
        // CRT 整牌 JS 样式配置（crt_js_signs_config.json，与上面的旧配置叠加）
        ClientinitSteps.put("CRTJsSignLoader", CRTJsSignLoader::register);
        ClientinitSteps.put("RouteMapOverride", InitClient::initRouteMapOverride);

        runClientInitSteps(ClientinitSteps);

        // 兜底：若首个 tick 时 JS 脚本列表仍为空（资源重载监听器时序/失败），主动补加载一次
        ClientTickEvent.CLIENT_POST.register(client -> ensureJsScriptsLoaded());
    }

    /**
     * 资源包字体覆盖：资源重载（F3+T / 应用资源包）后清空字体、文本量测、布局文字贴图、烘焙贴图缓存，
     * 让资源包里同名覆盖的字体在下一帧生效。
     *
     * <p>关键点：注册阶段**不触碰** {@code CustomFontTextureCache}，只在回调体里访问；
     * 该类静态初始化会创建 GL 动态纹理，在客户端初始化阶段调用 GL 会崩（lwjgl_opengl access violation）。</p>
     */
    private static void registerFontReloadListener() {
        mtr.client.CustomResources.registerReloadListener(resourceManager -> {
            try {
                com.Nanbin.client.Drawing.CustomFontTextureCache.instance.clearCache();
                com.Nanbin.client.CRTRailwaySignEditor.render.CRTSignLayoutPainter.clearCaches();
                com.Nanbin.client.JavaScriptSupport.JSSignTextureBaker.clearCaches();
            } catch (Throwable t) {
                LOGGER.warn("Failed to clear font/text texture caches after resource reload", t);
            }
        });
    }

    /** JS 脚本配置是否已确认加载。 */
    private static boolean jsScriptsVerified;

    private static void ensureJsScriptsLoaded() {
        if (jsScriptsVerified || MinecraftClient.getInstance() == null) {
            return;
        }
        jsScriptsVerified = true;
        if (JSSignConfig.getAllScripts().isEmpty()) {
            LOGGER.warn("JS sign scripts are still empty after resource reload - reloading now");
            JSSignLoader.reload();
            CRTJsSignLoader.reload();
        }
    }

    /** 每次启动游戏后按配置拉取线路图并覆盖；同时挂上每 tick 的自动恢复。 */
    private static void initRouteMapOverride() {
        RouteMapOverride.apply(NanbinClientConfig.getRouteMapUrl());
        ClientTickEvent.CLIENT_POST.register(client -> RouteMapOverride.tick());
    }

    /**
     * Registers creative-tab filters and block render layers.
     * These access blocks directly, so they must run after blocks are registered.
     */
    public static void initMenuAndRenderLayers() {
        Map<String, Runnable> ClientinitSteps = new LinkedHashMap<>();

        ClientinitSteps.put("FiltersGroup", FiltersGroup::init);
        ClientinitSteps.put("FiltersMenu", FiltersMenu::init);
        ClientinitSteps.put("RenderLayer", RenderLayerReg::init);

        runClientInitSteps(ClientinitSteps);
    }

    private static void runClientInitSteps(Map<String, Runnable> ClientinitSteps) {
        int currentStep = 1;

        for (Map.Entry<String, Runnable> step : ClientinitSteps.entrySet()) {
            LOGGER.info("Nanbin Create Mod is registering , Please wait... {} ({}/{})", step.getKey(), currentStep, ClientinitSteps.size());
            step.getValue().run();
            currentStep++;
        }
    }
}
