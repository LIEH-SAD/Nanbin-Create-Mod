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
    }

    public static void initRendering() {
        // Initialize MTR client-side packet registry (for C2S packet sending)
        Registry.setupClientPackets("packet");

        Map<String, Runnable> ClientinitSteps = new LinkedHashMap<>();

        ClientinitSteps.put("BlockEntityRender", BlockEntityRender::init);
        ClientinitSteps.put("BlockColor", BlockColor::init);
        ClientinitSteps.put("RouteMapOverride", InitClient::initRouteMapOverride);

        runClientInitSteps(ClientinitSteps);
        // 渲染器/方块颜色都先登记到本模组的 CLIENT_REGISTRY 队列，最后再统一 init 注册。
        // 不能提前 init：MTR 会在自己的初始化里 init 它自己的 RegistryClient，顺序不保证。
        Registry.initClient();
        LOGGER.info("Nanbin client registries initialized");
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