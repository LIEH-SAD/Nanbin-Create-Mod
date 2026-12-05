package com.Nanbin;

import com.Nanbin.client.ClientData.NanbinClientConfig;
import com.Nanbin.client.Drawing.RouteMapOverride;
import com.Nanbin.client.FiltersGroup.FiltersGroup;
import com.Nanbin.client.FiltersGroup.FiltersMenu;
import com.Nanbin.client.Registry.BlockColor;
import com.Nanbin.client.Registry.BlockEntityRender;
import com.Nanbin.client.Registry.RenderLayerReg;
import org.apache.logging.log4j.Logger;

import java.util.LinkedHashMap;
import java.util.Map;

public final class InitClient {
	public static final Logger LOGGER = Init.LOGGER;
	private static boolean filtersInitialized;
	private static boolean routeMapInitialized;
	/** 导视标志白名单是否已加载（资源管理器就绪后加载一次）。 */
	private static boolean signRegistryInitialized;

	private InitClient() {
	}

	public static void init() {
		LOGGER.info("Nanbin Create Mod client is initializing...");

		final Map<String, Runnable> clientInitSteps = new LinkedHashMap<>();

		clientInitSteps.put("RenderLayers", RenderLayerReg::init);
		clientInitSteps.put("BlockColors", BlockColor::init);
		clientInitSteps.put("BlockEntityRenderers", BlockEntityRender::init);

		int currentStep = 1;
		for (final Map.Entry<String, Runnable> step : clientInitSteps.entrySet()) {
			LOGGER.info("Nanbin Create Mod is registering, please wait... {} ({}/{})", step.getKey(), currentStep, clientInitSteps.size());
			step.getValue().run();
			currentStep++;
		}
	}

	public static void onClientTick() {
		if (!routeMapInitialized) {
			routeMapInitialized = true;
			RouteMapOverride.apply(NanbinClientConfig.getRouteMapUrl());
		}
		RouteMapOverride.tick();
		// 导视标志白名单 / 文字样式：等资源管理器就绪后加载一次
		// （4.1 的标志本体由 MTR 的 CustomResourceLoader 提供，本类只补白名单与私有样式键）
		if (!signRegistryInitialized && net.minecraft.client.MinecraftClient.getInstance().getResourceManager() != null) {
			signRegistryInitialized = true;
			try {
				com.Nanbin.client.CRTRailwaySignEditor.legacy.CRTSignRegistry.reload();
			} catch (Exception e) {
				LOGGER.error("CRT sign registry reload failed.", e);
			}
		}
		if (filtersInitialized) {
			return;
		}
		if (!FiltersGroup.isReady()) {
			return;
		}
		filtersInitialized = true;
		try {
			FiltersGroup.init();
			FiltersMenu.init();
			LOGGER.info("Nanbin Create Mod filters integration is ready.");
		} catch (Exception e) {
			LOGGER.error("Nanbin Create Mod filters integration failed.", e);
		}
	}
}
