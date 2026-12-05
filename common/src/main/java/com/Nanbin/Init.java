package com.Nanbin;

import com.Nanbin.Blocks.Blocks;
import com.Nanbin.Items.Items;
import com.Nanbin.ItemsGroup.ItemsGroup;
import com.Nanbin.Registry.SoundEvents;
import com.Nanbin.entity.BlockEntityTypes;
import com.Nanbin.packet.PacketHandler;
import mtr.Keys;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.util.LinkedHashMap;
import java.util.Map;

public final class Init {
    public static final String MOD_ID = "nanbin";
    public static final String MOD_NAME = "Nanbin Create Mod";
    public static final Logger LOGGER = LogManager.getLogger("Nanbin Create Mod");
    public static final String VERSION = "3.1";
    public static final String VERSION_DATA = "261205";
    public static boolean IS_TEST_VERSION = true;
    public static final String DESIGNED_MTR_VERSION = Keys.MOD_VERSION;
    public static final String FINAL_VERSION = VERSION + "." + VERSION_DATA + "+MTR" + DESIGNED_MTR_VERSION;
    /**
     * 整牌布局渲染能力的构建标记。
     *
     * <p>2026-09-30 的旧构建（{@code 3.1.261001}）里 {@code BlockEntityCRTRailwaySign}
     * 根本没有 {@code signLayout} 字段，整牌布局数据被完全忽略，
     * 表现为「只有黑框白底、没有文字图标」，而且日志里毫无痕迹。
     * 这个标记会打进日志横幅，便于一眼分辨手上装的是哪个构建。</p>
     */
    public static final String CRT_LAYOUT_BUILD = "2026-11-21-whole-sign-layout";

    public static void init() {
        LOGGER.info("Hello Nanbin!");

        PacketHandler.registerServerReceivers();

        long startTime = System.currentTimeMillis();
        Map<String, Runnable> initSteps = new LinkedHashMap<>();

        initSteps.put("Blocks", Blocks::init);
        initSteps.put("Items", Items::init);
        initSteps.put("ItemsGroup", ItemsGroup::init);
        initSteps.put("SoundEvents", SoundEvents::init);
        initSteps.put("BlockEntityTypes", BlockEntityTypes::init);

        int currentStep = 1;
        for (Map.Entry<String, Runnable> step : initSteps.entrySet()) {
            LOGGER.info("Nanbin Create Mod is registering , Please wait... {} ({}/{})", step.getKey(), currentStep, initSteps.size());
            step.getValue().run();
            currentStep++;
        }

        long endTime = System.currentTimeMillis();
        long duration = endTime - startTime;
        LOGGER.info("Nanbin Create Mod has successfully registered in {} ms.", duration);
    }
}