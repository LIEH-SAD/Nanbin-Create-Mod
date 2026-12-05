package com.Nanbin.mapping;

import mtr.client.ClientCache;
import mtr.client.ClientData;
import mtr.data.Platform;
import mtr.data.Route;
import mtr.data.Station;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * MTR 4.0 数据访问语义在本工程（YMTR 3.6.3）的收敛门面。
 *
 * <p>MTR 4.0 移植过来的绘制/编辑代码大量使用 {@code org.mtr.core.data.*} 上在 3.6.3 里
 * 不存在的语义，集中在这里补齐，避免每个渲染类各写一份：</p>
 *
 * <ul>
 *   <li><b>线路编号</b>：MTR 4.0 的 {@code Route.getRouteNumber()} 在 3.x 没有对应字段，
 *       3.x 的 {@code Route} 上唯一的编号字段是 {@code lightRailRouteNumber}；吊板线路图按
 *       {@link #routeMapLineNumber} 的阶梯取值（线路 id 的真实编号 → 站台关联线路的真实编号 →
 *       线路名推导），最后才用 {@link #cleanRouteNumber} 去掉「号线／线」；</li>
 *   <li><b>线路走向（SimplifiedRoute）</b>：3.6.3 没有 {@code SimplifiedRoute} 类，
 *       站台维度用 {@link ClientCache#requestPlatformIdToRoutes(long)}（返回
 *       {@code PlatformRouteDetails}），线路维度用 {@code ClientData.ROUTES} +
 *       {@code Route.platformIds} + 数据缓存里的站台/车站表重建；</li>
 *   <li><b>车站出口</b>：3.6.3 没有 {@code StationExit} 类，用
 *       {@code Station.getGeneratedExits()}（出口名 → 目的地列表）+ {@code Station.exits}
 *       （真实出口名集合）还原；编号复用 {@code Station.serializeExit/deserializeExit}。</li>
 *
 * <p><b>注意</b>：本类全部方法都在客户端数据 {@link ClientData#DATA_CACHE} 上工作，
 * 只能在客户端调用；数据未同步完成时一律返回空/null，调用方需按缺失处理（渲染回退字面文本）。</p>
 *
 * <p>数据来源与语义见 docs/MTR_DATA_BINDING.md（来源工程 docs 同名文档）。</p>
 */
public final class MtrData {

	private MtrData() {
	}

	// ═══════════════════════════════════════════════════════════════
	// 数据模型（镜像 MTR 4.0 的类型）
	// ═══════════════════════════════════════════════════════════════

	/**
	 * 镜像 MTR 4.0 {@code StationExit}：出口名（如 "A" / "A1" / "B2"）+ 目的地列表。
	 * MTR 3.6.3 的出口没有独立类型，只有 {@code Map<出口名, 目的地列表>}。
	 */
	public record StationExit(String name, List<String> destinations) {

		public StationExit {
			name = name == null ? "" : name;
			destinations = destinations == null ? Collections.emptyList() : List.copyOf(destinations);
		}
	}

	/** 镜像 MTR 4.0 {@code ClientCache.ColorNameTuple}：换乘线路的颜色 + 名称。 */
	public record ColorName(int color, String name) {

		public ColorName {
			color = color & 0xFFFFFF;
			name = name == null ? "" : name;
		}
	}

	/** 镜像 MTR 4.0 {@code PlatformRouteDetails.StationDetails}：线路图上一个车站及其换乘线路。 */
	public record StationDetail(String stationName, List<ColorName> interchangeRoutes) {

		public StationDetail {
			stationName = stationName == null ? "" : stationName;
			interchangeRoutes = interchangeRoutes == null ? Collections.emptyList() : List.copyOf(interchangeRoutes);
		}
	}

	/**
	 * 镜像 MTR 4.0 {@code SimplifiedRoute}（站台视角的线路走向信息），字段与
	 * {@code ClientCache.PlatformRouteDetails} 一一对应。
	 *
	 * @param routeName           线路名（可能含 {@code |} 中英分隔）
	 * @param routeColor          线路颜色（RGB，无 alpha）
	 * @param circularState       环线状态
	 * @param currentStationIndex 本站在该走向中的下标（0 = 首站；-1 = 未知）
	 * @param stationDetails      该走向按行车顺序的全部车站
	 */
	public record PlatformRoute(String routeName, int routeColor, Route.CircularState circularState,
			int currentStationIndex, List<StationDetail> stationDetails) {

		public PlatformRoute {
			routeName = routeName == null ? "" : routeName;
			routeColor = routeColor & 0xFFFFFF;
			stationDetails = stationDetails == null ? Collections.emptyList() : List.copyOf(stationDetails);
		}

		/** 是否环线（MTR 的线路走向标了 clockwise / anticlockwise）。 */
		public boolean isCircular() {
			return circularState != null && circularState != Route.CircularState.NONE;
		}
	}

	/** 一条线路走向上的一个站台（{@code Route.platformIds} 的一项 + 解析出的车站）。 */
	public record RoutePlatformView(long platformId, long stationId, String stationName,
			List<ColorName> interchangeRoutes) {

		public RoutePlatformView {
			stationName = stationName == null ? "" : stationName;
			interchangeRoutes = interchangeRoutes == null ? Collections.emptyList() : List.copyOf(interchangeRoutes);
		}
	}

	/**
	 * 从 3.6.3 的完整 {@code Route} 重建出的线路走向（镜像 MTR 4.0 {@code SimplifiedRoute} 的
	 * 线路视角：有序站台序列 + 环线状态），供线路图 / 上下站查询使用。
	 */
	public record RouteView(long routeId, String name, int color, Route.CircularState circularState,
			List<RoutePlatformView> platforms) {

		public RouteView {
			name = name == null ? "" : name;
			color = color & 0xFFFFFF;
			platforms = platforms == null ? Collections.emptyList() : List.copyOf(platforms);
		}

		/** 该走向里包含的站台 id 列表（按行车顺序）。 */
		public List<Long> platformIds() {
			final List<Long> ids = new ArrayList<>(platforms.size());
			for (final RoutePlatformView platform : platforms) {
				ids.add(platform.platformId());
			}
			return ids;
		}

		/** 该站台在本走向中的下标；不存在返回 -1（等价 MTR 4.0 {@code SimplifiedRoute#getPlatformIndex}）。 */
		public int getPlatformIndex(long platformId) {
			for (int i = 0; i < platforms.size(); i++) {
				if (platforms.get(i).platformId() == platformId) {
					return i;
				}
			}
			return -1;
		}

		/** 是否环线。 */
		public boolean isCircular() {
			return circularState != null && circularState != Route.CircularState.NONE;
		}
	}

	// ═══════════════════════════════════════════════════════════════
	// 线路基础查询
	// ═══════════════════════════════════════════════════════════════

	/** 全部线路（{@code ClientData.ROUTES} 的副本；数据未同步时为空列表）。 */
	public static List<Route> allRoutes() {
		try {
			return new ArrayList<>(ClientData.ROUTES);
		} catch (Throwable ignored) {
			return Collections.emptyList();
		}
	}

	/** 按线路颜色（RGB / ARGB 均可）找完整线路；找不到返回 null。 */
	@Nullable
	public static Route routeByColor(int color) {
		final int rgb = color & 0xFFFFFF;
		try {
			for (final Route route : ClientData.ROUTES) {
				if ((route.color & 0xFFFFFF) == rgb) {
					return route;
				}
			}
			// ROUTES 与数据缓存不同步时（sync 重建期间）再查 routeIdMap 兜底
			for (final Route route : ClientData.DATA_CACHE.routeIdMap.values()) {
				if (route != null && (route.color & 0xFFFFFF) == rgb) {
					return route;
				}
			}
		} catch (Throwable ignored) {
			// 数据尚未同步完成
		}
		return null;
	}

	/** 按线路 id 找完整线路；找不到返回 null。 */
	@Nullable
	public static Route routeById(long routeId) {
		try {
			final Route route = ClientData.DATA_CACHE.routeIdMap.get(routeId);
			if (route != null) {
				return route;
			}
			for (final Route candidate : ClientData.ROUTES) {
				if (candidate.id == routeId) {
					return candidate;
				}
			}
		} catch (Throwable ignored) {
			// 数据尚未同步完成
		}
		return null;
	}

	/** 按站台 id 找站台；找不到返回 null。 */
	@Nullable
	public static Platform platform(long platformId) {
		if (platformId == 0L) {
			return null;
		}
		try {
			return ClientData.DATA_CACHE.platformIdMap.get(platformId);
		} catch (Throwable ignored) {
			return null;
		}
	}

	/** 按车站 id 找车站；找不到返回 null。 */
	@Nullable
	public static Station station(long stationId) {
		if (stationId == 0L) {
			return null;
		}
		try {
			return ClientData.DATA_CACHE.stationIdMap.get(stationId);
		} catch (Throwable ignored) {
			return null;
		}
	}

	/** 全部车站（{@code stationIdMap} 的副本；数据未同步时为空列表）。 */
	public static List<Station> allStations() {
		try {
			return new ArrayList<>(ClientData.DATA_CACHE.stationIdMap.values());
		} catch (Throwable ignored) {
			return Collections.emptyList();
		}
	}

	/** 全部站台（{@code platformIdMap} 的副本；数据未同步时为空列表）。 */
	public static List<Platform> allPlatforms() {
		try {
			return new ArrayList<>(ClientData.DATA_CACHE.platformIdMap.values());
		} catch (Throwable ignored) {
			return Collections.emptyList();
		}
	}

	/** 站台所属车站；找不到返回 null。 */
	@Nullable
	public static Station stationForPlatform(long platformId) {
		if (platformId == 0L) {
			return null;
		}
		try {
			return ClientData.DATA_CACHE.platformIdToStation.get(platformId);
		} catch (Throwable ignored) {
			return null;
		}
	}

	/** 站台名（如 "1" / "2A"）；找不到返回 null。 */
	@Nullable
	public static String platformName(long platformId) {
		final Platform platform = platform(platformId);
		return platform == null || platform.name == null || platform.name.isEmpty() ? null : platform.name;
	}

	// ═══════════════════════════════════════════════════════════════
	// 线路走向（SimplifiedRoute 等价物）
	// ═══════════════════════════════════════════════════════════════

	/**
	 * 经过某站台的全部线路走向（MTR 4.0 {@code ClientData.simplifiedRoutes} 按站台过滤后的等价物）。
	 *
	 * <p>数据源 = {@link ClientCache#requestPlatformIdToRoutes(long)}；返回值里
	 * {@code currentStationIndex} 就是该站台在本走向中的下标。</p>
	 */
	public static List<PlatformRoute> routesForPlatform(long platformId) {
		if (platformId == 0L) {
			return Collections.emptyList();
		}
		final List<PlatformRoute> result = new ArrayList<>();
		try {
			final List<ClientCache.PlatformRouteDetails> details = ClientData.DATA_CACHE.requestPlatformIdToRoutes(platformId);
			if (details == null) {
				return Collections.emptyList();
			}
			for (final ClientCache.PlatformRouteDetails detail : details) {
				if (detail == null) {
					continue;
				}
				final List<StationDetail> stations = new ArrayList<>();
				if (detail.stationDetails != null) {
					for (final ClientCache.PlatformRouteDetails.StationDetails stationDetail : detail.stationDetails) {
						if (stationDetail == null) {
							continue;
						}
						final List<ColorName> interchanges = new ArrayList<>();
						if (stationDetail.interchangeRoutes != null) {
							for (final ClientCache.ColorNameTuple tuple : stationDetail.interchangeRoutes) {
								if (tuple != null) {
									interchanges.add(new ColorName(tuple.color, tuple.name));
								}
							}
						}
						stations.add(new StationDetail(stationDetail.stationName, interchanges));
					}
				}
				result.add(new PlatformRoute(detail.routeName, detail.routeColor, detail.circularState,
						detail.currentStationIndex, stations));
			}
		} catch (Throwable ignored) {
			// 客户端数据尚未同步完成时按空数据处理
		}
		return result;
	}

	/**
	 * 全部线路走向（从 3.6.3 的完整 {@link Route} 重建）：{@code Route.platformIds} 决定站序，
	 * 站名/换乘线路从数据缓存的 {@code platformIdMap} / {@code platformIdToStation} /
	 * {@code stationIdToRoutes} 补齐。
	 */
	public static List<RouteView> allRouteViews() {
		final List<RouteView> views = new ArrayList<>();
		for (final Route route : allRoutes()) {
			final RouteView view = routeView(route);
			if (view != null) {
				views.add(view);
			}
		}
		return views;
	}

	/** 经过某站台的全部线路走向（线路视角，等价 MTR 4.0 里 {@code getPlatformIndex(platformId) >= 0} 的筛子）。 */
	public static List<RouteView> routeViewsForPlatform(long platformId) {
		if (platformId == 0L) {
			return Collections.emptyList();
		}
		final List<RouteView> views = new ArrayList<>();
		for (final RouteView view : allRouteViews()) {
			if (view.getPlatformIndex(platformId) >= 0) {
				views.add(view);
			}
		}
		return views;
	}

	/** 按线路颜色找线路走向；找不到返回 null。 */
	@Nullable
	public static RouteView routeViewByColor(int color) {
		final Route route = routeByColor(color);
		return route == null ? null : routeView(route);
	}

	/** 把完整 {@link Route} 重建成 {@link RouteView}；route 为 null 时返回 null。 */
	@Nullable
	public static RouteView routeView(@Nullable Route route) {
		if (route == null) {
			return null;
		}
		try {
			final List<RoutePlatformView> platforms = new ArrayList<>();
			final ClientCache cache = ClientData.DATA_CACHE;
			for (final Route.RoutePlatform routePlatform : route.platformIds) {
				if (routePlatform == null) {
					continue;
				}
				final long platformId = routePlatform.platformId;
				final Platform platform = cache.platformIdMap.get(platformId);
				final Station station = cache.platformIdToStation.get(platformId);
				final long stationId = station != null ? station.id : 0L;
				final String stationName = station != null && station.name != null && !station.name.isEmpty()
						? station.name
						: platform != null && platform.name != null ? platform.name : "";
				final List<ColorName> interchanges = new ArrayList<>();
				if (stationId != 0L) {
					final Map<Integer, ClientCache.ColorNameTuple> routesAtStation = cache.stationIdToRoutes.get(stationId);
					if (routesAtStation != null) {
						for (final Map.Entry<Integer, ClientCache.ColorNameTuple> entry : routesAtStation.entrySet()) {
							if (entry.getValue() != null) {
								interchanges.add(new ColorName(entry.getValue().color, entry.getValue().name));
							}
						}
					}
				}
				platforms.add(new RoutePlatformView(platformId, stationId, stationName, interchanges));
			}
			return new RouteView(route.id, route.name, route.color, route.circularState, platforms);
		} catch (Throwable ignored) {
			// 数据尚未同步完成
			return null;
		}
	}

	// ═══════════════════════════════════════════════════════════════
	// 线路编号
	// ═══════════════════════════════════════════════════════════════

	/**
	 * 单条线路的编号快捷方式（MTR 4.0 {@code Route.getRouteNumber()} 的等价物）。
	 *
	 * <p>MTR 3.x 没有 {@code routeNumber} 字段，只有 {@code lightRailRouteNumber}，回退顺序：</p>
	 * <ol>
	 *   <li>{@code route.lightRailRouteNumber}（3.x 里唯一的真实编号字段）；</li>
	 *   <li>从 {@code route.name} 按 MTR 名称规则推导（{@link #deriveRouteNumberFromName}）；</li>
	 *   <li>去掉「号线／线」后缀（{@link #cleanRouteNumber}）。</li>
	 * </ol>
	 *
	 * <p>吊板线路图不要直接用这个方法：它拿不到「该站台其它线路」的兜底，请走
	 * {@link #routeMapLineNumber} / {@link #routeMapInterchangeNumber} 的编号阶梯。</p>
	 *
	 * <p>返回空串表示未知（不会返回 null，方便直接拼文本）。</p>
	 */
	public static String routeNumber(@Nullable Route route) {
		if (route == null) {
			return "";
		}
		final String realNumber = realRouteNumber(route);
		if (!realNumber.isEmpty()) {
			return realNumber;
		}
		return cleanRouteNumber(deriveRouteNumberFromName(route.name));
	}

	/** 按线路颜色取线路编号（等价 MTR 4.0 里 {@code findRoute(color).getRouteNumber()}）；未知返回空串。 */
	public static String routeNumberByColor(int color) {
		return routeNumber(routeByColor(color));
	}

	// ───────────────────────────────────────────────────────────────
	// 线路图编号阶梯（CRT 吊板线路图专用；1.19.2 / 1.20.1 两条分支语义一致）
	// ───────────────────────────────────────────────────────────────

	/**
	 * 真实编号字段：{@code Route.lightRailRouteNumber}。
	 *
	 * <p>MTR 3.x（3.6.6.1-patched / 3.2.2-hotfix-1）的 {@code mtr.data.Route} 上并没有 4.0 的
	 * {@code getRouteNumber()}，唯一的编号字段就是这个 {@code lightRailRouteNumber}
	 * （MTR 3.x 只在「轻轨线路」的编辑界面提供这个输入框，普通线路该字段为空）。
	 * 所以 3.x 的普通线路没有可用的编号数据，阶梯最后一步只能按线路名推导；
	 * 本类所有阶梯里的「真实编号」都指这个字段，绝不是从线路名推算出来的。</p>
	 *
	 * @return 清洗后的编号；route 为 null、数据未同步或字段为空时返回空串（不会返回 null）
	 */
	public static String realRouteNumber(@Nullable Route route) {
		if (route == null) {
			return "";
		}
		try {
			final String number = route.lightRailRouteNumber;
			return number == null || number.trim().isEmpty() ? "" : cleanRouteNumber(number);
		} catch (Throwable ignored) {
			return "";
		}
	}

	/**
	 * 全部同色线路（{@code ClientData.ROUTES} + {@code routeIdMap} 兜底）。
	 * 返回值可能有重复项，调用方只取第一个有效值即可。
	 */
	public static List<Route> routesByColor(int color) {
		final int rgb = color & 0xFFFFFF;
		final List<Route> routes = new ArrayList<>();
		try {
			for (final Route route : ClientData.ROUTES) {
				if (route != null && (route.color & 0xFFFFFF) == rgb) {
					routes.add(route);
				}
			}
			for (final Route route : ClientData.DATA_CACHE.routeIdMap.values()) {
				if (route != null && (route.color & 0xFFFFFF) == rgb) {
					routes.add(route);
				}
			}
		} catch (Throwable ignored) {
			// 数据尚未同步完成
		}
		return routes;
	}

	/**
	 * 同色线路里第一个非空的真实编号。
	 *
	 * <p>必须<b>遍历所有同色线路</b>，不能只取 {@link #routeByColor(int)} 返回的第一条：
	 * 同色线路可能有多条，第一条未必填了编号。</p>
	 *
	 * @return 编号；没有同色线路或都没填编号时返回空串
	 */
	public static String realRouteNumberByColor(int color) {
		for (final Route route : routesByColor(color)) {
			final String number = realRouteNumber(route);
			if (!number.isEmpty()) {
				return number;
			}
		}
		return "";
	}

	/**
	 * 站台关联线路里的真实编号：{@link #routeViewsForPlatform(long)} 给出带 route id 的走向，
	 * 再 {@link #routeById(long)} 取回完整 Route 读 {@code lightRailRouteNumber}。
	 *
	 * <p>{@code ClientCache.requestPlatformIdToRoutes} 返回的 {@code PlatformRouteDetails}
	 * 只有颜色和名称、没有 route id，所以这里用它保留了 id 的等价重建结果。</p>
	 *
	 * @param sameColorOnly true = 只认同色线路；false = 任意同站台线路
	 */
	private static String platformRealRouteNumber(long platformId, int preferredColor, boolean sameColorOnly) {
		if (platformId == 0L) {
			return "";
		}
		final int rgb = preferredColor & 0xFFFFFF;
		for (final RouteView view : routeViewsForPlatform(platformId)) {
			if (sameColorOnly && (view.color() & 0xFFFFFF) != rgb) {
				continue;
			}
			final String number = realRouteNumber(routeById(view.routeId()));
			if (!number.isEmpty()) {
				return number;
			}
		}
		return "";
	}

	/**
	 * 吊板线路图的线路编号阶梯（主线 / 支线共用），按顺序取、拿到非空立即返回，每步 null 安全且不外抛：
	 * <ol>
	 *   <li><b>按线路 id 找真实 Route</b>：{@link #routeById(long)} → {@link #realRouteNumber}；</li>
	 *   <li><b>该站台关联的线路</b>：{@link #routeViewsForPlatform(long)}，先同色、后任意
	 *       （仅当 {@code allowAnyRouteAtPlatform}）→ {@link #realRouteNumber}；</li>
	 *   <li>都取不到时返回空串 —— <b>严格只用 MTR 数据，不按线路名推测</b>。</li>
	 * </ol>
	 *
	 * <p>严格只用 MTR 数据：两步都取不到就返回空串，<b>不按线路名推测</b>（MTR 3.x 普通线路没有编号字段，圆徽宁可不显示数字）。</p>
	 *
	 * <p>第 2 步的「任意同站台线路」只给主线开 —— 客户端 sync 重建期间真实编号会短暂为空，
	 * 用同站台其它线路兜底可避免编号闪烁；支线传 false，因为异色走向是另一条线路，
	 * 拿它的编号会直接画错。</p>
	 *
	 * @param routeId                 线路 id；0 表示未知（跳过第 1 步）
	 * @param platformId              当前绘制的站台 id；0 表示未知（跳过第 2 步）
	 * @param preferredColor          优先匹配的线路颜色（RGB / ARGB 均可）
	 * @param allowAnyRouteAtPlatform 第 2 步是否允许退回「任意同站台线路」
	 * @return 编号；全部取不到时返回空串（不会返回 null）
	 */
	public static String routeMapLineNumber(long routeId, long platformId, int preferredColor,
			boolean allowAnyRouteAtPlatform) {
		if (routeId != 0L) {
			final String byRouteId = realRouteNumber(routeById(routeId));
			if (!byRouteId.isEmpty()) {
				return byRouteId;
			}
		}
		final String byPlatformSameColor = platformRealRouteNumber(platformId, preferredColor, true);
		if (!byPlatformSameColor.isEmpty()) {
			return byPlatformSameColor;
		}
		if (allowAnyRouteAtPlatform) {
			final String byPlatformAnyColor = platformRealRouteNumber(platformId, preferredColor, false);
			if (!byPlatformAnyColor.isEmpty()) {
				return byPlatformAnyColor;
			}
		}
		return "";
	}

	/**
	 * 吊板线路图换乘圆徽的编号阶梯。换乘表只有「颜色 + 名称」、没有 route id，所以按颜色认线路：
	 * <ol>
	 *   <li><b>遍历全部同色线路</b>（{@link #realRouteNumberByColor(int)}），第一个填了
	 *       {@code lightRailRouteNumber} 的就是它；</li>
	 *   <li>该站台同色关联线路的真实编号（换乘线路偶尔不在可见的 {@code ClientData.ROUTES} 副本里）；</li>
	 *   <li>都取不到时返回空串 —— <b>严格只用 MTR 数据，不按线路名推测</b>。</li>
	 * </ol>
	 *
	 * <p>这里绝不退回「异色线路」：颜色就是换乘线路的身份，取异色线路的编号一定是错的。</p>
	 */
	public static String routeMapInterchangeNumber(int color, long platformId) {
		final String byColor = realRouteNumberByColor(color);
		if (!byColor.isEmpty()) {
			return byColor;
		}
		final String byPlatformColor = platformRealRouteNumber(platformId, color, true);
		if (!byPlatformColor.isEmpty()) {
			return byPlatformColor;
		}
		return "";
	}

	/**
	 * 按 MTR 名称规则从线路名推导编号：先截 {@code ||}（隐藏的复合键），
	 * 再取 {@code |} 前的中文段。与来源工程 {@code RouteMapGenerator.deriveRouteNumberFromName} 逐字一致。
	 */
	public static String deriveRouteNumberFromName(@Nullable String routeName) {
		if (routeName == null || routeName.isEmpty()) {
			return "";
		}
		// MTR 规则：|| 之后的内容隐藏，只取第一部分
		final String primary = routeName.split("\\|\\|", -1)[0];
		final int separatorIndex = primary.indexOf('|');
		final String mainSegment = separatorIndex >= 0 ? primary.substring(0, separatorIndex) : primary;
		return mainSegment.trim();
	}

	/**
	 * 圆徽/编号里只放纯线路编号：MTR 的编号字段为空时会退回线路名（如「8线」「1号线」），
	 * 这里剥掉「号线／线」后缀 —— 但只有<b>剥完剩下的部分里还有 ASCII 字母／数字</b>时才剥。
	 * 否则中文线路名会被截断（「环线」以前会被截成「环」）。
	 *
	 * <p>示例：{@code 1号线 → 1}、{@code 8线 → 8}、{@code A线 → A}、{@code S1线 → S1}、
	 * {@code 宝山1号线 → 宝山1}、{@code 环线 → 环线}。</p>
	 */
	public static String cleanRouteNumber(@Nullable String routeNumber) {
		if (routeNumber == null) {
			return "";
		}
		final String trimmed = routeNumber.trim();
		final String stripped;
		if (trimmed.length() > 2 && trimmed.endsWith("号线")) {
			stripped = trimmed.substring(0, trimmed.length() - 2);
		} else if (trimmed.length() > 1 && trimmed.endsWith("线")) {
			stripped = trimmed.substring(0, trimmed.length() - 1);
		} else {
			return trimmed;
		}
		// 只有剥完仍是纯 ASCII 字母／数字才剥（防止「环线」被截成「环」）
		if (!hasAsciiAlphanumeric(stripped)) {
			return trimmed;
		}
		return stripped;
	}

	/** 是否含 ASCII 字母或数字（用来判断线路名里是否真的带编号）。 */
	private static boolean hasAsciiAlphanumeric(String value) {
		for (int i = 0; i < value.length(); i++) {
			final char c = value.charAt(i);
			if ((c >= '0' && c <= '9') || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
				return true;
			}
		}
		return false;
	}

	// ═══════════════════════════════════════════════════════════════
	// 车站出口
	// ═══════════════════════════════════════════════════════════════

	/**
	 * 车站出口列表（MTR 4.0 {@code Station.getExits()} 的等价物：出口名 + 目的地列表）。
	 *
	 * <p>3.6.3 的数据结构是 {@code Station.exits}（出口名 → 目的地列表）与
	 * {@link Station#getGeneratedExits()}（在真实出口之外额外生成「单字母父出口」汇总项，
	 * 父项的目的地是子出口目的地的并集）。这里用 {@code getGeneratedExits()} 取目的地，
	 * 但只用 {@code Station.exits} 里的真实出口名（过滤掉父字母汇总项，与 MTR 4.0
	 * {@code getStationExits(station, false)} 语义一致），按名称排序。</p>
	 */
	public static List<StationExit> stationExits(@Nullable Station station) {
		if (station == null) {
			return Collections.emptyList();
		}
		final Map<String, List<String>> generated;
		try {
			generated = station.getGeneratedExits();
		} catch (Throwable ignored) {
			return Collections.emptyList();
		}
		if (generated == null || generated.isEmpty()) {
			return Collections.emptyList();
		}
		final List<StationExit> result = new ArrayList<>();
		final Map<String, List<String>> rawExits = station.exits;
		if (rawExits != null && !rawExits.isEmpty()) {
			// 只用真实出口名（getGeneratedExits 里同时含单字母父出口与真实出口）
			for (final Map.Entry<String, List<String>> entry : generated.entrySet()) {
				if (entry.getKey() == null || !rawExits.containsKey(entry.getKey())) {
					continue;
				}
				final List<String> destinations = entry.getValue() == null
						? Collections.emptyList() : new ArrayList<>(entry.getValue());
				result.add(new StationExit(entry.getKey(), destinations));
			}
		}
		if (result.isEmpty()) {
			// 极端兜底：generated 的键集合与 exits 不同步时直接用完整出口表
			for (final Map.Entry<String, List<String>> entry : generated.entrySet()) {
				if (entry.getKey() == null) {
					continue;
				}
				final List<String> destinations = entry.getValue() == null
						? Collections.emptyList() : new ArrayList<>(entry.getValue());
				result.add(new StationExit(entry.getKey(), destinations));
			}
		}
		result.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
		return result;
	}

	/** 在车站出口列表里按名称找出口；找不到返回 null。 */
	@Nullable
	public static StationExit findStationExit(@Nullable Station station, @Nullable String exitName) {
		if (station == null || exitName == null || exitName.isEmpty()) {
			return null;
		}
		for (final StationExit exit : stationExits(station)) {
			if (exitName.equals(exit.name())) {
				return exit;
			}
		}
		return null;
	}

	/** 出口名 → 出口 id（复用 MTR 的 {@link Station#serializeExit(String)}；名称非法时返回 0）。 */
	public static long serializeExit(@Nullable String exitName) {
		if (exitName == null || exitName.isEmpty()) {
			return 0L;
		}
		try {
			return Station.serializeExit(exitName);
		} catch (Throwable ignored) {
			return 0L;
		}
	}

	/** 出口 id → 出口名（复用 MTR 的 {@link Station#deserializeExit(long)}；未知返回空串）。 */
	public static String deserializeExit(long exitId) {
		try {
			final String name = Station.deserializeExit(exitId);
			return name == null ? "" : name;
		} catch (Throwable ignored) {
			return "";
		}
	}

	// ═══════════════════════════════════════════════════════════════
	// 工具
	// ═══════════════════════════════════════════════════════════════

	/**
	 * 合并多座车站的站名（中/英各一行，多站用 " / " 连接），等价
	 * {@code CRTSignDataResolver.getStationNames} 的取值语义但纯数据化；
	 * 取不到数据时返回空列表。
	 */
	public static List<String> stationNames(List<Long> stationIds) {
		if (stationIds == null || stationIds.isEmpty()) {
			return Collections.emptyList();
		}
		final StringBuilder zh = new StringBuilder();
		final StringBuilder en = new StringBuilder();
		final LinkedHashSet<Long> seen = new LinkedHashSet<>();
		for (final Long stationId : stationIds) {
			if (stationId == null || !seen.add(stationId)) {
				continue;
			}
			final Station station = station(stationId);
			if (station == null) {
				continue;
			}
			appendSeparated(zh, splitName(station.name, true));
			appendSeparated(en, splitName(station.name, false));
		}
		if (zh.length() == 0 && en.length() == 0) {
			return Collections.emptyList();
		}
		final List<String> result = new ArrayList<>();
		result.add(zh.toString());
		if (en.length() > 0) {
			result.add(en.toString());
		}
		return result;
	}

	/**
	 * MTR 名称的两个约定：{@code ||} 之后是内部复合键（不显示）；
	 * {@code |} 分隔多语言，第 1 段中文、第 2 段英文。与来源工程
	 * {@code CRTSignDataResolver.splitName} 逐字一致。
	 */
	public static String splitName(@Nullable String name, boolean primary) {
		if (name == null || name.isEmpty()) {
			return "";
		}
		final int hideIndex = name.indexOf("||");
		final String visible = hideIndex >= 0 ? name.substring(0, hideIndex) : name;
		final String[] parts = visible.split("\\|", -1);
		final String value = primary || parts.length < 2 ? parts[0] : parts[1];
		return value == null ? "" : value.trim();
	}

	private static void appendSeparated(StringBuilder builder, @Nullable String value) {
		if (value == null || value.isEmpty()) {
			return;
		}
		if (builder.length() > 0) {
			builder.append(" / ");
		}
		builder.append(value);
	}
}
