package com.Nanbin.client.Registry;

import com.Nanbin.client.Render.*;
import com.Nanbin.entity.BlockEntityTypes;

import static com.Nanbin.mapping.Registry.CLIENT_REGISTRY;

public class BlockEntityRender {

    public static void init(){
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_STATION_NAME_1, (dispatcher) -> new RenderCRTStationName1(dispatcher, true));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_STATION_NAME_2, (dispatcher) -> new RenderCRTStationName2(dispatcher, true));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.ORDINARY_STATION_NAME, RenderOrdinaryStationName::new);
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_3_EVEN, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_3_ODD, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_4_EVEN, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_4_ODD, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_5_EVEN, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_5_ODD, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_6_EVEN, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_6_ODD, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_7_EVEN, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_7_ODD, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_8_EVEN, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_8_ODD, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_9_EVEN, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_9_ODD, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_10_EVEN, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_10_ODD, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_11_EVEN, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_11_ODD, (dispatcher) -> new RenderCRTRailwaySign(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.BLOCK_ROAD_NAME, RenderRoadNameBlock::new);
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_APG_DOOR_1, (dispatcher) -> new RenderCRTAPGDoor1<>(dispatcher, 2));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_APG_DOOR_2, (dispatcher) -> new RenderCRTAPGDoor2<>(dispatcher, 2));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_STATION_INFO_1, RenderCRTStationInfo1::new);
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_STATION_INFO_1_DOUBLE, RenderCRTStationInfo1Double::new);
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_PSD_DOOR_1, (dispatcher) -> new RenderCRTPSDDoor1<>(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_PSD_TOP_1, RenderCRTPSDTop1::new);
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_WALL_1, (dispatcher) -> new RenderCRTRailwaySignWall1<>(dispatcher));
        CLIENT_REGISTRY.registerBlockEntityRenderer(BlockEntityTypes.CRT_RAILWAY_SIGN_WALL_2, RenderCRTRailwaySignWall2::new);
        com.Nanbin.Init.LOGGER.info("Queued {} custom block entity renderers", 31);
    }
}