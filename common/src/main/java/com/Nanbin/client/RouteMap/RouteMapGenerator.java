package com.Nanbin.client.RouteMap;

import com.Nanbin.InitClient;
import org.mtr.client.MinecraftClientData;
import org.mtr.config.Config;
import org.mtr.core.data.Platform;
import org.mtr.core.data.Route;
import org.mtr.core.data.SimplifiedRoute;
import org.mtr.core.data.Station;
import org.mtr.libraries.it.unimi.dsi.fastutil.ints.IntArrayList;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;

import java.util.function.BiConsumer;

/**
 * 线路信息解析工具。
 * <p>
 * 4.1 适配：{@code org.mtr.mod.client.MinecraftClientData} → {@code org.mtr.client.MinecraftClientData}；
 * {@code org.mtr.mod.config.Config} → {@code org.mtr.config.Config}；
 * 原来 implements 的 {@code org.mtr.mod.data.IGui} 在 4.1 是 {@code org.mtr.data.IGui}，
 * 但这里其实没用到它的任何成员，所以直接去掉。
 * {@code org.apache.logging.log4j.util.BiConsumer} 只是巧合同名，用标准的
 * {@link java.util.function.BiConsumer}。
 */
public class RouteMapGenerator {

	protected static int scale;
	protected static int lineSize;
	protected static int lineSpacing;
	protected static int fontSizeBig;
	protected static int fontSizeSmall;

	public static final int MIN_VERTICAL_SIZE = 5;

	public static void setConstants() {
		scale = (int) Math.pow(2, Config.getClient().getDynamicTextureResolution() + 5);
		lineSize = scale / 8;
		lineSpacing = lineSize * 3 / 2;
		fontSizeBig = lineSize * 2;
		fontSizeSmall = fontSizeBig / 2;
	}

	protected static String getStationName(long platformId) {
		final Platform platform = MinecraftClientData.getInstance().platformIdMap.get(platformId);
		final Station station = platform == null ? null : platform.area;
		return station == null ? "" : station.getName();
	}

	protected static IntArrayList getRouteStream(long platformId, BiConsumer<SimplifiedRoute, Integer> nonTerminatingCallback) {
		final IntArrayList colors = new IntArrayList();
		final IntArrayList terminatingColors = new IntArrayList();
		MinecraftClientData.getInstance().simplifiedRoutes.stream().filter(simplifiedRoute -> simplifiedRoute.getPlatformIndex(platformId) >= 0).sorted().forEach(simplifiedRoute -> {
			final int currentStationIndex = simplifiedRoute.getPlatformIndex(platformId);
			if (currentStationIndex < simplifiedRoute.getPlatforms().size() - 1) {
				nonTerminatingCallback.accept(simplifiedRoute, currentStationIndex);
				if (!colors.contains(simplifiedRoute.getColor())) {
					colors.add(simplifiedRoute.getColor());
				}
			} else {
				if (!terminatingColors.contains(simplifiedRoute.getColor())) {
					terminatingColors.add(simplifiedRoute.getColor());
				}
			}
		});
		if (colors.isEmpty()) {
			colors.addAll(terminatingColors);
		}
		return colors;
	}

	/**
	 * 解析服务指定站台的线路信息（主题色、线路色、线路编号）。
	 * <p>
	 * 与线路颜色同源：simplifiedRoutes 采用增量更新，不会像 platform.routes 那样每次 sync 被清空重建。
	 * 编号优先用服务端同步到方块实体的真实 routeNumber，其次完整 Route 的 routeNumber，
	 * 都没有时按 MTR 名称规则从 simplifiedRoute.getName() 推导，保证编号与颜色同时可获取。
	 *
	 * @param platformId        保存的站台 ID；0 表示未配置
	 * @param fallbackColor     无线路数据时的回退颜色（通常为站名颜色）
	 * @param syncedRouteNumber 服务端同步到方块实体的线路编号，可能为 null 或空串
	 * @return 解析结果；themeColor/routeColor/routeNumber 在数据缺失时回退
	 */
	public static ResolvedRouteData resolveRouteData(long platformId, int fallbackColor, String syncedRouteNumber) {
		int themeColor = fallbackColor;
		int routeColor = fallbackColor;
		String routeNumber = syncedRouteNumber == null ? "" : syncedRouteNumber;

		try {
			final MinecraftClientData clientData = MinecraftClientData.getInstance();
			final Platform platform = platformId == 0 ? null : clientData.platformIdMap.get(platformId);

			if (platformId != 0) {
				Route route = null;
				for (final SimplifiedRoute simplifiedRoute : clientData.simplifiedRoutes) {
					if (simplifiedRoute.getPlatformIndex(platformId) >= 0) {
						routeColor = simplifiedRoute.getColor();
						if (routeNumber.isEmpty()) {
							routeNumber = deriveRouteNumberFromName(simplifiedRoute.getName());
						}
						// 先查 routeIdMap（由 Data.sync 重建），未命中时再遍历 data.routes 兜底，
						// 避免 routeIdMap 重建与 simplifiedRoutes 增量更新之间短暂不同步导致编号丢失
						route = clientData.routeIdMap.get(simplifiedRoute.getId());
						if (route == null) {
							for (final Route candidate : clientData.routes) {
								if (candidate.getId() == simplifiedRoute.getId()) {
									route = candidate;
									break;
								}
							}
						}
						if (route != null) {
							// 完整 Route 可用时，优先使用其真实的线路编号字段
							final String realNumber = route.getRouteNumber();
							if (realNumber != null && !realNumber.isEmpty()) {
								routeNumber = realNumber;
							}
							themeColor = route.getColor();
						} else {
							themeColor = simplifiedRoute.getColor();
						}
						break;
					}
				}

				// 兜底：platform.routes 关联数据（sync 期间可能暂时为空，但会随后恢复）
				if (routeNumber.isEmpty() && platform != null && !platform.routes.isEmpty()) {
					final Route fallbackRoute = platform.routes.iterator().next();
					final String fallbackNumber = fallbackRoute.getRouteNumber();
					if (fallbackNumber != null && !fallbackNumber.isEmpty()) {
						routeNumber = fallbackNumber;
					}
					themeColor = fallbackRoute.getColor();
					routeColor = fallbackRoute.getColor();
				}
			}
		} catch (Exception e) {
			InitClient.LOGGER.error("RouteMapGenerator: Error resolving route data for platform {}", platformId, e);
		}

		return new ResolvedRouteData(themeColor, routeColor, routeNumber);
	}

	/**
	 * 与线路颜色同源的编号推导：完整 Route 数据未同步时，从 simplifiedRoute.getName() 提取编号。
	 */
	public static String deriveRouteNumberFromName(String routeName) {
		if (routeName == null || routeName.isEmpty()) {
			return "";
		}
		// MTR 规则：|| 之后的内容隐藏，只取第一部分
		final String primary = routeName.split("\\|\\|", -1)[0];
		// 取主要段（第一个 | 之前），即线路名称的显式部分
		final int separatorIndex = primary.indexOf('|');
		final String mainSegment = separatorIndex >= 0 ? primary.substring(0, separatorIndex) : primary;
		return mainSegment.trim();
	}

	/**
	 * 圆徽编号清洗：MTR 的编号字段为空时会退回线路名（「1号线」「8线」），这里剥掉「号线／线」后缀。
	 * <p>
	 * 只有「剥掉后缀后剩余部分里还有 ASCII 字母/数字」时才剥 —— 否则「环线」会被截成「环」。
	 * 「1号线」→「1」、「8线」→「8」、「S1号线」→「S1」、「宝山1号线」→「宝山1」、「环线」→「环线」。
	 * </p>
	 */
	public static String cleanRouteNumber(String routeNumber) {
		if (routeNumber == null) {
			return "";
		}
		final String trimmed = routeNumber.trim();
		final String stripped;
		if (trimmed.length() > 2 && trimmed.endsWith("号线")) {
			stripped = trimmed.substring(0, trimmed.length() - 2).trim();
		} else if (trimmed.length() > 1 && trimmed.endsWith("线")) {
			stripped = trimmed.substring(0, trimmed.length() - 1).trim();
		} else {
			return trimmed;
		}
		return stripped.isEmpty() || !hasAsciiAlphanumeric(stripped) ? trimmed : stripped;
	}

	/** 是否含 ASCII 字母或数字（判断线路名里是否真的带编号）。 */
	private static boolean hasAsciiAlphanumeric(String value) {
		for (int i = 0; i < value.length(); i++) {
			final char character = value.charAt(i);
			if ((character >= '0' && character <= '9') || (character >= 'a' && character <= 'z') || (character >= 'A' && character <= 'Z')) {
				return true;
			}
		}
		return false;
	}

	/** 按 id 取完整 Route：routeIdMap 由 Data.sync 重建，可能短暂缺项，未命中时再遍历 data.routes 兜底。 */
	private static Route routeById(long routeId) {
		final MinecraftClientData clientData = MinecraftClientData.getInstance();
		final Route fromIdMap = clientData.routeIdMap.get(routeId);
		if (fromIdMap != null) {
			return fromIdMap;
		}
		for (final Route route : clientData.routes) {
			if (route.getId() == routeId) {
				return route;
			}
		}
		return null;
	}

	/** 真实编号：字段为空时返回空串，由调用方继续走下一级（绝不用线路名覆盖手上的真实编号）。 */
	private static String realRouteNumber(Route route) {
		if (route == null) {
			return "";
		}
		final String number = route.getRouteNumber();
		return number == null ? "" : number.trim();
	}

	/** 按 id 取真实编号；数据未同步时返回空串，由调用方继续走下一级。 */
	public static String routeNumberById(long routeId) {
		return realRouteNumber(routeById(routeId));
	}

	/**
	 * 按颜色取真实编号（换乘圆徽用）：同色线路可能不止一条，必须取第一个「真的有编号」的，
	 * 不能拿到第一条就收工。颜色比较忽略 alpha，与渲染器的线路色比较保持一致。
	 */
	public static String routeNumberByColor(int color) {
		for (final Route route : MinecraftClientData.getInstance().routes) {
			if ((route.getColor() & 0xFFFFFF) == (color & 0xFFFFFF)) {
				final String number = realRouteNumber(route);
				if (!number.isEmpty()) {
					return number;
				}
			}
		}
		return "";
	}

	/**
	 * 站台关联线路的真实编号：先找同色线路，再退到该站台的任意线路。
	 * 用于 routeIdMap 尚未同步、但 platform.routes 已经带着服务端编号的那一小段时间。
	 */
	public static String routeNumberForPlatform(Platform platform, int preferredColor) {
		if (platform == null || platform.routes == null) {
			return "";
		}
		for (final Route route : platform.routes) {
			if ((route.getColor() & 0xFFFFFF) == (preferredColor & 0xFFFFFF)) {
				final String number = realRouteNumber(route);
				if (!number.isEmpty()) {
					return number;
				}
			}
		}
		for (final Route route : platform.routes) {
			final String number = realRouteNumber(route);
			if (!number.isEmpty()) {
				return number;
			}
		}
		return "";
	}

	/**
	 * 吊板线路图的线路编号：严格只用 MTR 数据（线路 id → 同色线路）。
	 * MTR 里没填线路编号时返回空串 —— 不按线路名推测，圆徽宁可不显示数字。
	 */
	public static String resolveLineNumber(long routeId, int color) {
		final String fromId = routeNumberById(routeId);
		return fromId.isEmpty() ? routeNumberByColor(color) : fromId;
	}

	/**
	 * 吊板门上方站牌所需的显示数据，全部由站台 ID 解析（数据源与 RenderCRTStationName1 同源）。
	 *
	 * @param previousStationName 线路上一站名，线路首站（非环线）时为 null
	 * @param nextStationName     线路下一站名，线路末站（非环线）时为 null
	 * @param lineColor           线路颜色；无线路数据时回退为站色
	 */
	public static final class PSDStationData {

		private final String stationName;
		private final String previousStationName;
		private final String nextStationName;
		private final String routeNumber;
		private final String stationNumber;
		private final int lineColor;

		public PSDStationData(String stationName, String previousStationName, String nextStationName, String routeNumber, String stationNumber, int lineColor) {
			this.stationName = stationName;
			this.previousStationName = previousStationName;
			this.nextStationName = nextStationName;
			this.routeNumber = routeNumber;
			this.stationNumber = stationNumber;
			this.lineColor = lineColor;
		}

		public String stationName() {
			return stationName;
		}

		public String previousStationName() {
			return previousStationName;
		}

		public String nextStationName() {
			return nextStationName;
		}

		public String routeNumber() {
			return routeNumber;
		}

		public String stationNumber() {
			return stationNumber;
		}

		public int lineColor() {
			return lineColor;
		}
	}

	/**
	 * 解析吊板门上方站牌所需数据。站名/车站编号取自站台与所属车站，
	 * 前/后一站取自 platformId 所在 simplifiedRoute 的前后索引（环线首尾相接）。
	 *
	 * @return 站台不存在时返回 null（渲染器据此不绘制站牌）
	 */
	public static PSDStationData resolvePSDStationData(long platformId) {
		if (platformId == 0) {
			return null;
		}
		try {
			final MinecraftClientData clientData = MinecraftClientData.getInstance();
			final Platform platform = clientData.platformIdMap.get(platformId);
			if (platform == null) {
				return null;
			}

			final Station station = platform.area;
			final String stationName = station == null ? "" : station.getName();
			final String stationNumber = platform.getName() == null ? "" : platform.getName();
			String previousStationName = null;
			String nextStationName = null;
			String routeNumber = "";
			boolean hasRealNumber = false;
			int lineColor = station == null ? 0 : station.getColor();

			for (final SimplifiedRoute simplifiedRoute : clientData.simplifiedRoutes) {
				final int index = simplifiedRoute.getPlatformIndex(platformId);
				if (index < 0) {
					continue;
				}

				lineColor = simplifiedRoute.getColor();
				// 严格只用 MTR 数据：不按线路名推测编号
				routeNumber = "";
				final boolean circular = simplifiedRoute.getCircularState() != Route.CircularState.NONE;
				final int stationCount = simplifiedRoute.getPlatforms().size();

				if (index > 0) {
					previousStationName = simplifiedRoute.getPlatforms().get(index - 1).getStationName();
				} else if (index == 0 && circular && stationCount > 0) {
					// 环线：首站的前一站是末站
					previousStationName = simplifiedRoute.getPlatforms().get(stationCount - 1).getStationName();
				}

				if (index + 1 < stationCount) {
					nextStationName = simplifiedRoute.getPlatforms().get(index + 1).getStationName();
				} else if (circular && stationCount > 0) {
					// 环线：末站的后一站是首站
					nextStationName = simplifiedRoute.getPlatforms().get(0).getStationName();
				}

				// 按线路 id 取 MTR 真实编号
				final String realNumber = routeNumberById(simplifiedRoute.getId());
				if (!realNumber.isEmpty()) {
					routeNumber = realNumber;
					hasRealNumber = true;
				}
				break;
			}

			// 兜底：routeIdMap/data.routes 尚未同步时，用 platform.routes 里真实的线路编号字段
			if (!hasRealNumber) {
				final String fallbackNumber = routeNumberForPlatform(platform, lineColor);
				if (!fallbackNumber.isEmpty()) {
					routeNumber = fallbackNumber;
				}
			}

			return new PSDStationData(stationName, previousStationName, nextStationName, routeNumber, stationNumber, lineColor);
		} catch (Exception e) {
			InitClient.LOGGER.error("RouteMapGenerator: Error resolving PSD sign data for platform {}", platformId, e);
			return null;
		}
	}
	public record ResolvedRouteData(int themeColor, int routeColor, String routeNumber) {
	}

	protected record StationPosition(float x, float y, boolean isCommon) {
	}

	protected record StationPositionGrouped(StationPosition stationPosition, int stationOffset, IntArrayList interchangeColors, ObjectArrayList<String> interchangeNames) {
	}
}
