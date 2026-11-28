package com.Nanbin;

import com.Nanbin.client.ClientData.NanbinClientConfig;
import com.Nanbin.client.Drawing.RouteMapOverride;
import com.Nanbin.client.FiltersGroup.FiltersGroup;
import com.Nanbin.client.FiltersGroup.FiltersMenu;
import com.Nanbin.client.Registry.BlockColor;
import com.Nanbin.client.Registry.BlockEntityRender;
import com.Nanbin.client.Registry.RenderLayerReg;
import com.Nanbin.mapping.Registry;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.LinkedHashMap;
import java.util.Map;

public final class InitClient {
    public static final Logger LOGGER = LogManager.getLogger("Nanbin Create Mod");

    public static void init() {
        LOGGER.info("Nanbin {} | MTR {} | CRT whole-sign layout rendering enabled (build {})",
                Init.FINAL_VERSION, Init.DESIGNED_MTR_VERSION, Init.CRT_LAYOUT_BUILD);
        initRendering();
        initMenuAndRenderLayers();
        // 开发期 GUI 冒烟截图：仅当设置 NANBIN_GUITOUR 环境变量时生效
        com.Nanbin.dev.GuiShotTour.init();
    }

    public static void initRendering() {
        // Initialize MTR client-side packet registry (for C2S packet sending)
        Registry.setupClientPackets("packet");
        Registry.initClient();

        Map<String, Runnable> ClientinitSteps = new LinkedHashMap<>();

        ClientinitSteps.put("BlockEntityRender", BlockEntityRender::init);
        ClientinitSteps.put("BlockColor", BlockColor::init);
        ClientinitSteps.put("RouteMapOverride", InitClient::initRouteMapOverride);

        runClientInitSteps(ClientinitSteps);
    }

    /** 每次启动游戏后按配置拉取线路图并覆盖；同时挂上每 tick 的自动恢复。 */
    private static void initRouteMapOverride() {
        RouteMapOverride.apply(NanbinClientConfig.getRouteMapUrl());
        Registry.CLIENT_REGISTRY.eventRegistryClient.registerEndClientTick(RouteMapOverride::tick);
    }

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