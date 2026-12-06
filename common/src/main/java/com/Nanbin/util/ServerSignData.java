package com.Nanbin.util;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import mtr.data.Platform;
import mtr.data.RailwayData;
import mtr.data.Route;
import mtr.data.Station;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

/**
 * 服务端线路数据查询。
 *
 * <p>专用服务器上不存在 {@code net.minecraft.client.*}（含 {@code ClientPlayerEntity}）与
 * {@code mtr.client.*}：服务端代码一旦引用它们就会抛 {@code NoClassDefFoundError}。
 * 因此方块实体的线路解析只能走 {@link RailwayData} / {@code mtr.data}，
 * 渲染专用的 {@code ClientData} 不得出现在本类。</p>
 */
public final class ServerSignData {

	private ServerSignData() {
	}

	/** 当前世界的铁路数据；客户端、世界为空或数据未就绪时返回 null。 */
	public static RailwayData data(World world) {
		if (world == null || world.isClient) {
			return null;
		}
		try {
			return RailwayData.getInstance(world);
		} catch (Exception e) {
			return null;
		}
	}

	/** 按方块坐标查所属车站：先查坐标缓存，再按车站区域匹配。 */
	public static Station findStationAt(World world, BlockPos pos) {
		final RailwayData data = data(world);
		if (data == null || pos == null) {
			return null;
		}
		final Station direct = data.dataCache.blockPosToStation.get(pos);
		if (direct != null) {
			return direct;
		}
		for (final Station station : data.stations) {
			if (station.inArea(pos.getX(), pos.getZ())) {
				return station;
			}
		}
		return null;
	}

	/** 收集车站内线路的 颜色 -> 编号；已存在的颜色不覆盖。 */
	public static void collectRouteNumbers(World world, Station station, LongAVLTreeSet colors, Long2ObjectOpenHashMap<String> out) {
		final RailwayData data = data(world);
		if (data == null || station == null || colors == null || out == null) {
			return;
		}
		for (final Platform platform : data.platforms) {
			if (data.dataCache.platformIdToStation.get(platform.id) != station) {
				continue;
			}
			for (final Route route : data.routes) {
				if (route.getPlatformIdIndex(platform.id) < 0) {
					continue;
				}
				final long color = route.color;
				if (colors.contains(color) && !out.containsKey(color)) {
					final String number = routeNumber(route);
					if (!number.isEmpty()) {
						out.put(color, number);
					}
				}
			}
		}
	}

	/** 站台上第一条有编号线路的显示编号；无则空串。 */
	public static String resolvePlatformRouteNumber(World world, long platformId) {
		final RailwayData data = data(world);
		if (data == null || data.dataCache.platformIdMap.get(platformId) == null) {
			return "";
		}
		for (final Route route : data.routes) {
			if (route.getPlatformIdIndex(platformId) >= 0) {
				final String number = routeNumber(route);
				if (!number.isEmpty()) {
					return number;
				}
			}
		}
		return "";
	}

	/** 线路显示编号：轻轨编号优先，其次从线路名推导。 */
	public static String routeNumber(Route route) {
		if (route == null) {
			return "";
		}
		if (route.lightRailRouteNumber != null && !route.lightRailRouteNumber.isEmpty()) {
			return route.lightRailRouteNumber;
		}
		return deriveRouteNumberFromName(route.name);
	}

	/** MTR 线路名规则：{@code ||} 之后隐藏，{@code |} 分隔中英；取首个可见段作为编号。 */
	public static String deriveRouteNumberFromName(String routeName) {
		if (routeName == null || routeName.isEmpty()) {
			return "";
		}
		final String primary = routeName.split("\\|\\|", -1)[0];
		final int separatorIndex = primary.indexOf('|');
		final String mainSegment = separatorIndex >= 0 ? primary.substring(0, separatorIndex) : primary;
		return mainSegment.trim();
	}
}
