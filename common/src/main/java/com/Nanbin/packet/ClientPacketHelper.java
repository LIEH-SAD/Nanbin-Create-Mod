package com.Nanbin.packet;

import com.Nanbin.Registry.RegBlock.BlockCRTRailwaySign;
import com.Nanbin.Registry.RegBlock.BlockCRTRailwaySignMiddle;
import com.Nanbin.Registry.RegBlock.BlockCRTRailwaySignWall1;
import com.Nanbin.client.CRTRailwaySignEditor.editor.CRTSignEditorHost;
import com.Nanbin.client.CRTRailwaySignEditor.editor.CRTSignEditorHostImpl;
import com.Nanbin.client.CRTRailwaySignEditor.legacy.CRTSignLegacyImporter;
import com.Nanbin.client.CRTRailwaySignEditor.render.CRTSignDataResolver;
import com.Nanbin.client.Screen.CRTSignEditorScreen;
import com.Nanbin.signage.crt.CRTSignDataContext;
import com.Nanbin.signage.crt.CRTSignLayout;
import mtr.block.BlockRailwaySign;
import net.minecraft.block.BlockState;
import net.minecraft.client.world.ClientWorld;
import java.util.function.LongFunction;
import com.Nanbin.Registry.RegBlock.BlockCRTStationInfo1;
import com.Nanbin.Registry.RegBlock.BlockCRTStationInfo1Double;
import com.Nanbin.client.Screen.BusTicketProcessorScreen;
import com.Nanbin.client.Screen.RailwaySignDoubleScreen;
import com.Nanbin.client.Screen.RoadNameScreen;
import com.Nanbin.client.Screen.StationInfoScreen;
import com.Nanbin.client.Screen.TicketMachineScreen;
import com.Nanbin.mapping.Registry;
import it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import mtr.client.ClientData;
import mtr.data.NameColorDataBase;
import mtr.data.Station;
import mtr.screen.DashboardListSelectorScreen;
import mtr.screen.RailwaySignScreen;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;

public class ClientPacketHelper {

    public static void openRailwaySignScreen(BlockPos blockPos) {
        openScreen(new RailwaySignScreen(blockPos), screen -> screen instanceof RailwaySignScreen);
    }

    public static void openRoadNameScreen(BlockPos blockPos, String[] texts) {
        openScreen(new RoadNameScreen(blockPos, texts), screen -> screen instanceof RoadNameScreen);
    }

    public static void saveRoadNameScreen(BlockPos blockPos, String[] texts) {
        Registry.sendPacketToServer(PacketHandler.PACKET_UPDATE_ROAD_NAME, buf -> {
            buf.writeBlockPos(blockPos);
            buf.writeVarInt(texts.length);
            for (String text : texts) {
                buf.writeString(text);
            }
        });
    }

    public static void openTicketMachineScreen(int balance) {
        openScreen(new TicketMachineScreen(balance), screen -> screen instanceof TicketMachineScreen);
    }

    public static void openBusTicketProcessorScreen(BlockPos blockPos, int mode, int amount) {
        openScreen(new BusTicketProcessorScreen(blockPos, mode, amount), screen -> screen instanceof BusTicketProcessorScreen);
    }

    public static void openStationInfoScreen(BlockPos blockPos, String url, boolean isFront) {
        openScreen(new StationInfoScreen(blockPos, url, isFront), screen -> screen instanceof StationInfoScreen);
    }

    /** 保存站台信息屏的 URL 与所选站台。 */
    public static void saveStationInfoScreen(BlockPos blockPos, String url, LongAVLTreeSet selectedIds, boolean isFront) {
        Registry.sendPacketToServer(PacketHandler.PACKET_UPDATE_STATION_INFO, buf -> {
            buf.writeBlockPos(blockPos);
            buf.writeString(url == null ? "" : url);
            buf.writeVarInt(selectedIds.size());
            for (final long id : selectedIds) {
                buf.writeLong(id);
            }
            buf.writeBoolean(isFront);
        });
    }

	/** 打开站台选择器（选中站台的 ID 直接写回传入的集合）；选完立即回到配置界面并保存。 */
    public static void openPlatformSelectionScreen(BlockPos blockPos, LongAVLTreeSet selectedIds, StationInfoScreen parent) {
        final Station station = findStationForSelection(blockPos);
        final List<NameColorDataBase> platformsForList = new ArrayList<>();
        if (station != null) {
            platformsForList.addAll(ClientData.DATA_CACHE.requestStationIdToPlatforms(station.id).values());
            platformsForList.sort(Comparator.comparing(data -> data.name));
        }
        MinecraftClient.getInstance().setScreen(new DashboardListSelectorScreen(() -> {
            MinecraftClient.getInstance().setScreen(parent);
            saveStationInfoScreen(blockPos, parent.getUrl(), selectedIds, parent.isFront());
        }, platformsForList, selectedIds, false, false));
    }

    public static Station findStationForSelection(BlockPos blockPos) {
        final Station direct = ClientData.DATA_CACHE.blockPosToStation.get(blockPos);
        if (direct != null) {
            return direct;
        }
        for (final Station station : ClientData.STATIONS) {
            if (station.inArea(blockPos.getX(), blockPos.getZ())) {
                return station;
            }
        }
        return null;
    }

    // ─── 车站查询缓存（渲染端用） ───────────────────────────────────────────

    /** 车站查询缓存有效期（毫秒）：出口信息条每次布局都会问同一坐标，避免反复遍历 MTR 数据。 */
    private static final long STATION_CACHE_TTL_MS = 2000L;
    /** 车站查询缓存条目上限（一个世界里同时可见的指示牌数量级）。 */
    private static final int STATION_CACHE_LIMIT = 64;
    private static final java.util.Map<Long, StationCacheEntry> STATION_CACHE =
            new java.util.LinkedHashMap<Long, StationCacheEntry>(16, 0.75F, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<Long, StationCacheEntry> eldest) {
                    return size() > STATION_CACHE_LIMIT;
                }
            };

    /** 一次车站查询的结果（{@code station} 允许为 null：查询过但当前没有车站）。 */
    private static final class StationCacheEntry {
        private final Station station;
        private final long time;

        private StationCacheEntry(Station station, long time) {
            this.station = station;
            this.time = time;
        }
    }

    /**
     * {@link #findStationForSelection(BlockPos)} 的缓存版：世界渲染每个牌子每帧都会调用，
     * 而精确匹配/最近站台/全图最近站三层兜底并不便宜，因此按坐标缓存 2 秒。
     */
    public static Station findStationForSelectionCached(BlockPos blockPos) {
        if (blockPos == null) {
            return null;
        }
        final long key = blockPos.asLong();
        final long now = System.currentTimeMillis();
        synchronized (STATION_CACHE) {
            final StationCacheEntry cached = STATION_CACHE.get(key);
            if (cached != null && now - cached.time < STATION_CACHE_TTL_MS) {
                return cached.station;
            }
        }
        final Station station = findStationForSelection(blockPos);
        synchronized (STATION_CACHE) {
            STATION_CACHE.put(key, new StationCacheEntry(station, now));
        }
        return station;
    }

    // ─── 打开方块实体对应的屏幕（来源 PacketOpenBlockEntityScreen） ───────────

    /**
     * 按方块类型分派打开对应界面：墙挂式 CRT 导视牌 → 整条牌的布局编辑器；
     * CRT 铁路导视牌 → 布局编辑器；其余回退到 MTR 原版铁路指示牌界面。
     */
    public static void openBlockEntityScreen(BlockPos blockPos) {
        final ClientWorld world = MinecraftClient.getInstance().world;
        if (world != null) {
            final BlockState state = world.getBlockState(blockPos);
            if (state.getBlock() instanceof BlockCRTRailwaySignWall1) {
                openCRTSignWallEditor(world, blockPos, state);
                return;
            }
            if (state.getBlock() instanceof BlockCRTRailwaySignMiddle) {
                // 中间格没有方块实体：先定位整条牌的端部（端部方块实体上才有布局数据），再打开布局编辑器。
                openCRTSignEditor(world, BlockCRTRailwaySign.resolveEditorPos(world, blockPos));
                return;
            }
            if (state.getBlock() instanceof BlockCRTRailwaySign) {
                openCRTSignEditor(world, blockPos);
                return;
            }
        }
        openRailwaySignScreen(blockPos);
    }

    /** 打开 CRT 站台/导视牌界面（语义等价于原版铁路指示牌界面）。 */
    public static void openCRTPlatformScreen(BlockPos blockPos) {
        openRailwaySignScreen(blockPos);
    }

    /** 打开 CRT 铁路导视牌的自由布局编辑器；无布局数据时先用旧格子数据转一份。 */
    public static void openCRTSignEditor(ClientWorld world, BlockPos blockPos) {
        final BlockEntity blockEntity = world.getBlockEntity(blockPos);
        if (blockEntity instanceof BlockRailwaySign.TileEntityRailwaySign entity) {
            final LongFunction<String> routeNumberGetter;
            final String savedLayoutJson;
            if (entity instanceof BlockCRTRailwaySign.BlockEntityCRTRailwaySign crtEntity) {
                routeNumberGetter = crtEntity::getRouteNumber;
                savedLayoutJson = crtEntity.getSignLayout();
            } else {
                routeNumberGetter = color -> "";
                savedLayoutJson = "";
            }
            final String[] signIds = entity.getSignIds();
            final boolean hasSavedLayout = savedLayoutJson != null && !savedLayoutJson.isEmpty();
            CRTSignLayout layout = hasSavedLayout ? CRTSignLayout.fromJson(savedLayoutJson) : null;
            if (layout == null) {
                layout = CRTSignLegacyImporter.convert(signIds, new LongAVLTreeSet(entity.getSelectedIds()), routeNumberGetter);
            }
            final boolean geometryFixed = layout.normalizeGeometry(signIds == null ? 0 : signIds.length);
            final CRTSignDataContext data = new CRTSignDataResolver(routeNumberGetter, findStationForSelection(blockPos));
            final String baselineJson = hasSavedLayout ? savedLayoutJson : layout.toJson();
            final CRTSignEditorHost host = new CRTSignEditorHostImpl(blockPos, baselineJson);
            if (geometryFixed && hasSavedLayout) {
                host.save(layout);
            }
            openScreen(new CRTSignEditorScreen(null, blockPos, layout, data, host), screen -> screen instanceof CRTSignEditorScreen);
            return;
        }
        openRailwaySignScreen(blockPos);
    }

    /** 墙挂导视牌：任意一格用刷子打开整条牌的编辑器；布局存在整条牌的起始方块实体上。 */
    public static void openCRTSignWallEditor(ClientWorld world, BlockPos blockPos, BlockState state) {
        final BlockPos start = BlockCRTRailwaySignWall1.findStart(world, blockPos, state);
        final List<BlockPos> run = BlockCRTRailwaySignWall1.collectRun(world, start);
        if (run.isEmpty()) {
            return;
        }
        final int cellsPerBlock = BlockCRTRailwaySignWall1.CELLS_PER_BLOCK;
        final String[] cells = new String[run.size() * cellsPerBlock];
        final LongAVLTreeSet selectedIds = new LongAVLTreeSet();
        LongFunction<String> routeNumberGetter = color -> "";
        String savedLayoutJson = "";
        for (int i = 0; i < run.size(); i++) {
            final BlockCRTRailwaySignWall1.BlockEntity entity = BlockCRTRailwaySignWall1.getBlockEntity(world, run.get(i));
            if (entity != null) {
                for (int j = 0; j < cellsPerBlock; j++) {
                    cells[i * cellsPerBlock + j] = entity.getSignId(j);
                }
                selectedIds.addAll(entity.getSelectedIds());
                if (i == 0) {
                    routeNumberGetter = entity::getRouteNumber;
                    savedLayoutJson = entity.getSignLayout();
                }
            }
        }
        final boolean hasSavedLayout = savedLayoutJson != null && !savedLayoutJson.isEmpty();
        CRTSignLayout layout = hasSavedLayout ? CRTSignLayout.fromJson(savedLayoutJson) : null;
        if (layout == null) {
            layout = CRTSignLegacyImporter.convert(cells, selectedIds, routeNumberGetter);
        }
        final boolean geometryFixed = layout.normalizeGeometry(cells.length);
        final CRTSignDataContext data = new CRTSignDataResolver(routeNumberGetter, findStationForSelection(start));
        final String baselineJson = hasSavedLayout ? savedLayoutJson : layout.toJson();
        final CRTSignEditorHost host = new CRTSignEditorHostImpl(start, baselineJson);
        if (geometryFixed && hasSavedLayout) {
            host.save(layout);
        }
        openScreen(new CRTSignEditorScreen(null, start, layout, data, host), screen -> screen instanceof CRTSignEditorScreen);
    }

    /** 打开多行指示牌编辑器（2 行 × 7 格），数据变动 / 关闭时写回服务端。 */
    public static void openRailwaySignDoubleScreen(BlockPos blockPos, boolean isFront) {
        final World world = MinecraftClient.getInstance().world;
        if (world == null) {
            return;
        }
        final BlockEntity blockEntity = world.getBlockEntity(blockPos);
        MinecraftClient.getInstance().setScreen(new RailwaySignDoubleScreen(blockPos, isFront,
                () -> saveStationInfoSign(blockPos, getSignIds(blockEntity, isFront), getSelectedIds(blockEntity, isFront), isFront)));
    }

    private static String[][] getSignIds(BlockEntity blockEntity, boolean isFront) {
        if (blockEntity instanceof BlockCRTStationInfo1.BlockEntity entity) {
            return entity.getSignIds();
        } else if (blockEntity instanceof BlockCRTStationInfo1Double.BlockEntity entity) {
            return entity.getSignIds(isFront);
        }
        return new String[2][7];
    }

    private static List<LongAVLTreeSet> getSelectedIds(BlockEntity blockEntity, boolean isFront) {
        if (blockEntity instanceof BlockCRTStationInfo1.BlockEntity entity) {
            return entity.getSelectedIds();
        } else if (blockEntity instanceof BlockCRTStationInfo1Double.BlockEntity entity) {
            return entity.getSelectedIds(isFront);
        }
        final List<LongAVLTreeSet> fallback = new ArrayList<>();
        fallback.add(new LongAVLTreeSet());
        fallback.add(new LongAVLTreeSet());
        return fallback;
    }

    private static void saveStationInfoSign(BlockPos blockPos, String[][] signIds, List<LongAVLTreeSet> selectedIds, boolean isFront) {
        Registry.sendPacketToServer(PacketHandler.PACKET_UPDATE_STATION_INFO_SIGN, buf -> {
            buf.writeBlockPos(blockPos);
            buf.writeVarInt(signIds.length);
            for (final String[] lineIds : signIds) {
                buf.writeVarInt(lineIds.length);
                for (final String signId : lineIds) {
                    buf.writeString(signId == null ? "" : signId);
                }
            }
            for (int i = 0; i < signIds.length; i++) {
                final LongAVLTreeSet lineIds = i < selectedIds.size() ? selectedIds.get(i) : new LongAVLTreeSet();
                buf.writeVarInt(lineIds.size());
                for (final long id : lineIds) {
                    buf.writeLong(id);
                }
            }
            buf.writeBoolean(isFront);
        });
    }

    public static void syncTicketMachineBalance(int balance) {
        final Screen currentScreen = MinecraftClient.getInstance().currentScreen;
        if (currentScreen instanceof TicketMachineScreen screen) {
            screen.updateBalance(balance);
        }
    }

    private static void openScreen(Screen screen, Predicate<Screen> isInstance) {
        MinecraftClient minecraftClient = MinecraftClient.getInstance();
        Screen currentScreen = minecraftClient.currentScreen;
        if (currentScreen == null || !isInstance.test(currentScreen)) {
            minecraftClient.setScreen(screen);
        }
    }
}