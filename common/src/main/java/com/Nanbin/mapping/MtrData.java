package com.Nanbin.mapping;

import org.jetbrains.annotations.Nullable;
import org.mtr.client.MinecraftClientData;
import org.mtr.core.data.Platform;
import org.mtr.core.data.Route;
import org.mtr.core.data.SimplifiedRoute;
import org.mtr.core.data.SimplifiedRoutePlatform;
import org.mtr.core.data.Station;
import org.mtr.screen.RailwaySignScreen;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * MTR 数据访问在本工程（1.21.1 / MTR 4.1）的收敛门面。
 *
 * <p>编辑器/渲染代码只依赖本类，不直接摸 {@code org.mtr.core.data.*} 的细节。
 * 4.1 的数据模型比 3.6.3 更完整（线路有 {@code getRouteNumber()}、
 * {@code SimplifiedRoute} 有完整站序），所以这里基本上是对 4.1 公开 API 的薄包装。</p>
 *
 * <p>全部方法都在客户端数据上工作，数据未同步完成时返回空/null。</p>
 */
public final class MtrData {

	private MtrData() {
	}

	// ═══════════════════════════════════════════════════════════════
	// 数据模型
	// ═══════════════════════════════════════════════════════════════

	/** 出口名 + 目的地列表（镜像 MTR 4.1 {@code StationExit}）。 */
	public record StationExit(String name, List<String> destinations) {

		public StationExit {
			name = name == null ? "" : name;
			destinations = destinations == null ? Collections.emptyList() : List.copyOf(destinations);
		}
	}

	/** 换乘线路的颜色 + 名称。 */
	public record ColorName(int color, String name) {

		public ColorName {
			color = color & 0xFFFFFF;
			name = name == null ? "" : name;
		}
	}

	/** 线路走向上的一个站台。 */
	public record RoutePlatformView(long platformId, long stationId, String stationName,
			List<ColorName> interchangeRoutes) {

		public RoutePlatformView {
			stationName = stationName == null ? "" : stationName;
			interchangeRoutes = interchangeRoutes == null ? Collections.emptyList() : List.copyOf(interchangeRoutes);
		}
	}

	/**
	 * 线路走向（MTR 4.1 {@code SimplifiedRoute} 的稳定视图）：
	 * 名称/颜色/环线状态 + 按行车顺序的站台序列。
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

		/** 该站台在本走向中的下标；不存在返回 -1。 */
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
	// 基础查询
	// ═══════════════════════════════════════════════════════════════

	private static MinecraftClientData data() {
		return MinecraftClientData.getInstance();
	}

	/** 全部线路（数据未同步时为空列表）。 */
	public static List<Route> allRoutes() {
		try {
			return new ArrayList<>(data().routes);
		} catch (Throwable ignored) {
			return Collections.emptyList();
		}
	}

	/** 按线路颜色找线路；找不到返回 null。 */
	@Nullable
	public static Route routeByColor(int color) {
		final int rgb = color & 0xFFFFFF;
		try {
			for (final Route route : data().routes) {
				if ((route.getColor() & 0xFFFFFF) == rgb) {
					return route;
				}
			}
		} catch (Throwable ignored) {
			// 数据尚未同步完成
		}
		return null;
	}

	/** 按线路 id 找线路；找不到返回 null。 */
	@Nullable
	public static Route routeById(long routeId) {
		try {
			final Route route = data().routeIdMap.get(routeId);
			if (route != null) {
				return route;
			}
			for (final Route candidate : data().routes) {
				if (candidate.getId() == routeId) {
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
			return data().platformIdMap.get(platformId);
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
			return data().stationIdMap.get(stationId);
		} catch (Throwable ignored) {
			return null;
		}
	}

	/** 全部车站。 */
	public static List<Station> allStations() {
		try {
			return new ArrayList<>(data().stations);
		} catch (Throwable ignored) {
			return Collections.emptyList();
		}
	}

	/** 全部站台。 */
	public static List<Platform> allPlatforms() {
		try {
			return new ArrayList<>(data().platforms);
		} catch (Throwable ignored) {
			return Collections.emptyList();
		}
	}

	/** 站台名（如 "1" / "2A"）；找不到返回 null。 */
	@Nullable
	public static String platformName(long platformId) {
		final Platform platform = platform(platformId);
		if (platform == null) {
			return null;
		}
		try {
			final String name = platform.getName();
			return name == null || name.isEmpty() ? null : name;
		} catch (Throwable ignored) {
			return null;
		}
	}

	// ═══════════════════════════════════════════════════════════════
	// 线路走向
	// ═══════════════════════════════════════════════════════════════

	/** 全部线路走向。 */
	public static List<RouteView> allRouteViews() {
		final List<RouteView> views = new ArrayList<>();
		try {
			for (final SimplifiedRoute route : data().simplifiedRoutes) {
				final RouteView view = toView(route);
				if (view != null) {
					views.add(view);
				}
			}
		} catch (Throwable ignored) {
			// 数据尚未同步完成
		}
		return views;
	}

	/** 经过某站台的全部线路走向。 */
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
		for (final RouteView view : allRouteViews()) {
			if ((view.color() & 0xFFFFFF) == (color & 0xFFFFFF)) {
				return view;
			}
		}
		return null;
	}

	@Nullable
	private static RouteView toView(@Nullable SimplifiedRoute route) {
		if (route == null) {
			return null;
		}
		try {
			final List<RoutePlatformView> platforms = new ArrayList<>();
			for (final SimplifiedRoutePlatform platform : route.getPlatforms()) {
				if (platform == null) {
					continue;
				}
				platforms.add(new RoutePlatformView(platform.getPlatformId(), platform.getStationId(),
						platform.getStationName(), interchangeRoutes(platform.getStationId())));
			}
			return new RouteView(route.getId(), route.getName(), route.getColor(), route.getCircularState(), platforms);
		} catch (Throwable ignored) {
			return null;
		}
	}

	private static List<ColorName> interchangeRoutes(long stationId) {
		if (stationId == 0L) {
			return Collections.emptyList();
		}
		try {
			final Station station = station(stationId);
			if (station == null) {
				return Collections.emptyList();
			}
			final List<ColorName> result = new ArrayList<>();
			for (final Route route : station.getOneInterchangeRouteFromEachColor(false)) {
				if (route != null) {
					result.add(new ColorName(route.getColor(), route.getName()));
				}
			}
			return result;
		} catch (Throwable ignored) {
			return Collections.emptyList();
		}
	}

	// ═══════════════════════════════════════════════════════════════
	// 线路编号
	// ═══════════════════════════════════════════════════════════════

	/** 线路编号（MTR 4.1 {@code Route#getRouteNumber()}）；未知返回空串。 */
	public static String routeNumber(@Nullable Route route) {
		if (route == null) {
			return "";
		}
		try {
			return cleanRouteNumber(route.getRouteNumber());
		} catch (Throwable ignored) {
			return "";
		}
	}

	/** 按线路颜色取线路编号；未知返回空串。 */
	public static String routeNumberByColor(int color) {
		return routeNumber(routeByColor(color));
	}

	/** 从线路名推导编号：先截 {@code ||}（隐藏的复合键），再取 {@code |} 前的中文段。 */
	public static String deriveRouteNumberFromName(@Nullable String routeName) {
		if (routeName == null || routeName.isEmpty()) {
			return "";
		}
		final String primary = routeName.split("\\|\\|", -1)[0];
		final int separatorIndex = primary.indexOf('|');
		final String mainSegment = separatorIndex >= 0 ? primary.substring(0, separatorIndex) : primary;
		return mainSegment.trim();
	}

	/**
	 * 只放纯线路编号：剥掉「号线／线」后缀 —— 只有剥完剩下的部分里还有 ASCII 字母／数字时才剥，
	 * 否则中文线路名会被截断（「环线」会被截成「环」）。
	 */
	public static String cleanRouteNumber(@Nullable String routeNumber) {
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

	// ═══════════════════════════════════════════════════════════════
	// 车站出口
	// ═══════════════════════════════════════════════════════════════

	/** 车站出口列表（MTR 4.1 {@code Station#getExits()}）。 */
	public static List<StationExit> stationExits(@Nullable Station station) {
		if (station == null) {
			return Collections.emptyList();
		}
		try {
			final List<StationExit> result = new ArrayList<>();
			for (final org.mtr.core.data.StationExit exit : station.getExits()) {
				if (exit == null) {
					continue;
				}
				result.add(new StationExit(exit.getName(), new ArrayList<>(exit.getDestinations())));
			}
			result.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
			return result;
		} catch (Throwable ignored) {
			return Collections.emptyList();
		}
	}

	/** 出口名 → 出口 id（复用 MTR 的序列化规则；名称非法时返回 0）。 */
	public static long serializeExit(@Nullable String exitName) {
		if (exitName == null || exitName.isEmpty()) {
			return 0L;
		}
		try {
			return RailwaySignScreen.serializeExit(exitName);
		} catch (Throwable ignored) {
			return 0L;
		}
	}

	/** 出口 id → 出口名（在全部车站的出口里按 id 反查；未知返回空串）。 */
	public static String deserializeExit(long exitId) {
		if (exitId == 0L) {
			return "";
		}
		try {
			for (final Station station : data().stations) {
				for (final org.mtr.core.data.StationExit exit : station.getExits()) {
					if (exit != null && serializeExit(exit.getName()) == exitId) {
						return exit.getName() == null ? "" : exit.getName();
					}
				}
			}
		} catch (Throwable ignored) {
			// 数据尚未同步完成
		}
		return "";
	}

	/** 按出口 id 找出口；未知返回 null。 */
	@Nullable
	public static StationExit findExit(@Nullable Station station, long exitId) {
		if (station == null || exitId == 0L) {
			return null;
		}
		for (final StationExit exit : stationExits(station)) {
			if (serializeExit(exit.name()) == exitId) {
				return exit;
			}
		}
		return null;
	}

	// ═══════════════════════════════════════════════════════════════
	// 工具
	// ═══════════════════════════════════════════════════════════════

	/** 合并多座车站的站名（中/英各一行，多站用 " / " 连接）。 */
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
			appendSeparated(zh, splitName(station.getName(), true));
			appendSeparated(en, splitName(station.getName(), false));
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
	 * {@code |} 分隔多语言，第 1 段中文、第 2 段英文。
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
