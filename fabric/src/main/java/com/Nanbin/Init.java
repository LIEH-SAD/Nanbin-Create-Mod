package com.Nanbin;

import com.Nanbin.Blocks.Blocks;
import com.Nanbin.Items.Items;
import com.Nanbin.ItemsGroup.ItemsGroup;
import com.Nanbin.Registry.SoundEvents;
import com.Nanbin.entity.BlockEntityTypes;
import com.Nanbin.packet.*;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;
import org.mtr.mapping.holder.Identifier;
import org.mtr.mapping.registry.Registry;
import org.mtr.mod.Keys;

import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

public final class Init {
    public static final String MOD_ID = "nanbin";
    public static final String MOD_NAME = "Nanbin Create Mod";
    public static final Logger LOGGER = LogManager.getLogger("Nanbin Create Mod");
    public static final Registry REGISTRY = new Registry();
    /** 构建版本号：由构建脚本从 gradle.properties 写入 classpath:nanbin_version.properties。 */
    public static final String BUILD_VERSION = readBuildVersion();
    /** 主版本（如 3.1）；南滨扩展会引用这个字段。 */
    public static final String VERSION = versionPart(BUILD_VERSION, 2);
    /** 构建序号（如 361205，已去掉 -hotfix 之类的限定符）；南滨扩展会引用这个字段。 */
    public static final String VERSION_DATA = versionPart(BUILD_VERSION, 3);
    public static boolean IS_TEST_VERSION = true;   //未发布版本特殊标记
    public static final String DESIGNED_MTR_VERSION = Keys.MOD_VERSION;
    public static final String FINAL_VERSION = BUILD_VERSION + "+MTR" + DESIGNED_MTR_VERSION;

    /** 读取构建脚本写入的版本号；资源缺失（例如 IDE 直跑未经过 processResources）时返回 unknown。 */
    private static String readBuildVersion() {
        try (InputStream stream = Init.class.getResourceAsStream("/nanbin_version.properties")) {
            if (stream != null) {
                final Properties properties = new Properties();
                properties.load(stream);
                final String version = properties.getProperty("version", "").trim();
                if (!version.isEmpty()) {
                    return version;
                }
            }
        } catch (Exception e) {
            LOGGER.warn("Failed to read nanbin_version.properties", e);
        }
        return "unknown";
    }

    /** 取版本号前 count 段（忽略 + 元数据与 - 限定符）：3.1.361205-hotfix -> 3.1 / 361205。 */
    private static String versionPart(String version, int count) {
        final String[] parts = version.split("\\+", 2)[0].split("\\.");
        final StringBuilder builder = new StringBuilder();
        for (int i = 0; i < count && i < parts.length; i++) {
            String part = parts[i];
            if (i == count - 1) {
                final int dash = part.indexOf('-');
                if (dash > 0) {
                    part = part.substring(0, dash);
                }
            }
            if (builder.length() > 0) {
                builder.append('.');
            }
            builder.append(part);
        }
        return builder.toString();
    }
    public static final String CRT_LAYOUT_BUILD = "2026-11-28-mtr4-render-diagnostics";

    public static void init() {
        LOGGER.info("Hello Nanbin!");

        long startTime = System.currentTimeMillis();
        Map<String, Runnable> initSteps = new LinkedHashMap<>();

        initSteps.put("ItemsGroup", ItemsGroup::init);
        initSteps.put("SoundEvents", SoundEvents::init);
        initSteps.put("Blocks", Blocks::init);
        initSteps.put("BlockEntityTypes", BlockEntityTypes::init);
        initSteps.put("Items", Items::init);
        initSteps.put("Packet", () -> {
            REGISTRY.setupPackets(new Identifier(MOD_ID, "packet"));
            REGISTRY.registerPacket(PacketOpenBlockEntityScreen.class, PacketOpenBlockEntityScreen::new);
            REGISTRY.registerPacket(PacketOpenCRTPlatformScreen.class, PacketOpenCRTPlatformScreen::new);
            REGISTRY.registerPacket(PacketOpenRoadNameScreen.class, PacketOpenRoadNameScreen::new);
            REGISTRY.registerPacket(PacketUpdateCustomColor.class, PacketUpdateCustomColor::new);
            REGISTRY.registerPacket(PacketUpdateRoadNameData.class, PacketUpdateRoadNameData::new);
            REGISTRY.registerPacket(PacketUpdateRouteNameCell.class, PacketUpdateRouteNameCell::new);
            REGISTRY.registerPacket(PacketUpdateTrainArrival.class, PacketUpdateTrainArrival::new);
            REGISTRY.registerPacket(PacketOpenTicketMachineScreen.class, PacketOpenTicketMachineScreen::new);
            REGISTRY.registerPacket(PacketAddCustomBalance.class, PacketAddCustomBalance::new);
            REGISTRY.registerPacket(PacketSyncCustomBalance.class, PacketSyncCustomBalance::new);
            REGISTRY.registerPacket(PacketOpenBusTicketProcessorScreen.class, PacketOpenBusTicketProcessorScreen::new);
            REGISTRY.registerPacket(PacketUpdateBusTicketProcessor.class, PacketUpdateBusTicketProcessor::new);
            REGISTRY.registerPacket(PacketOpenStationInfoScreen.class, PacketOpenStationInfoScreen::new);
            REGISTRY.registerPacket(PacketUpdateStationInfoData.class, PacketUpdateStationInfoData::new);
            REGISTRY.registerPacket(PacketUpdateStationInfoSignData.class, PacketUpdateStationInfoSignData::new);
            REGISTRY.registerPacket(PacketUpdateCRTSignLayout.class, PacketUpdateCRTSignLayout::new);
        });

        int currentStep = 1;

        for (Map.Entry<String, Runnable> step : initSteps.entrySet()) {
            LOGGER.info("Nanbin Create Mod is registering , Please wait... {} ({}/{})", step.getKey(), currentStep, initSteps.size());
            step.getValue().run();
            currentStep++;
        }

        long endTime = System.currentTimeMillis();
        long duration = endTime - startTime;
        LOGGER.info("Nanbin Create Mod has successfully registered in {} ms.", duration);
        REGISTRY.init();
    }
}
