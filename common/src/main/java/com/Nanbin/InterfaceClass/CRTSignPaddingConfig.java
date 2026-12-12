package com.Nanbin.InterfaceClass;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import mtr.client.CustomResources;
import net.minecraft.client.MinecraftClient;
import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * CRT 元素默认内边距配置（读 {@code assets/nanbin/signs.json} 的扩展字段）。
 *
 * <p>MTR 3.6.6 也会读同一份 signs.json（{@code CustomResources} 加载标志贴图），
 * 所以这里只使用 MTR 不识别的两个新键：顶层 {@code defaults} 与单标志的 {@code padding}；
 * 既有字段名/类型一律不动。</p>
 *
 * <pre>
 * {
 *   "defaults": { "textPadding": 0.2, "iconPadding": 0.15, "adjacentScale": 0.5 },
 *   "signs": [ { "id": "nanbin_arrow", "textureResource": "...", "padding": 0.1 } ]
 * }
 * </pre>
 *
 * <p>语义（全部是「行高比例」，clamp 到 [0,1]）：</p>
 * <ul>
 *   <li>{@code defaults.textPadding}：新建文本类元素（含箭头）的四边内边距基准（缺省 0.2）；</li>
 *   <li>{@code defaults.iconPadding}：新建 ICON 元素的四边内边距基准（缺省 0.15）；</li>
 *   <li>{@code BILINGUAL_GRID}（街道名称）固定用 0.1，不读 {@code defaults.textPadding}；</li>
 *   <li>{@code defaults.adjacentScale}：相邻自动内边距的折半比例，限制在 (0,1]（缺省 0.5）；</li>
 *   <li>{@code signs[].padding}：该标志作为 ICON 使用时的基准边距，优先于 {@code defaults.iconPadding}；
 *       支持数字（四边统一）与 {@code {"top":…,"right":…,"bottom":…,"left":…}} 两种写法。</li>
 * </ul>
 *
 * <p>资源重载：挂在 MTR 的 {@link CustomResources#registerReloadListener}（与本分支
 * {@code InitClient} 里字体缓存重载同一个入口），由 {@link com.Nanbin.InitClient} 调用一次
 * {@link #register()}。解析结果缓存为不可变快照；解析失败降级到默认值并只告警一次，绝不抛异常。</p>
 */
public final class CRTSignPaddingConfig {

	/** 标志定义文件（与 MTR / NanbinSignLoader 读取的是同一份）。 */
	public static final Identifier SIGNS_ID = new Identifier("nanbin", "signs.json");

	/** 默认文本类基准内边距（行高比例；箭头同此档）。 */
	public static final float DEFAULT_TEXT_PADDING = 0.2F;
	/** 默认 ICON 基准内边距（行高比例）。 */
	public static final float DEFAULT_ICON_PADDING = 0.15F;
	/** 街道名称（BILINGUAL_GRID）固定基准：两层文字上下都已占满，边距比其他文本更窄。 */
	public static final float DEFAULT_GRID_PADDING = 0.1F;
	/** 默认相邻折半比例（0.2 → 相邻侧 0.1）。 */
	public static final float DEFAULT_ADJACENT_SCALE = 0.5F;

	private static final String SOURCE_TEXT = "defaults.textPadding";
	private static final String SOURCE_TEXT_SIGN = "defaults.textSignPadding";
	private static final String SOURCE_ICON = "defaults.iconPadding";
	private static final String SOURCE_GRID = "type.bilingualGrid";
	private static final String SOURCE_SPACE = "type.space";

	/** 当前快照（不可变；资源重载时整体替换）。 */
	private static volatile Snapshot snapshot = Snapshot.DEFAULTS;
	/** 是否已成功从资源包解析过（false 时尝试惰性解析一次）。 */
	private static volatile boolean loaded;
	/** 惰性解析是否已尝试（资源未就绪时不反复读）。 */
	private static boolean lazyAttempted;
	/** 解析失败是否已经告警过（只告警一次）。 */
	private static boolean warned;

	private CRTSignPaddingConfig() {
	}

	// ─── 对外查询 ────────────────────────────────────────────────────

	/**
	 * 注册资源重载监听。应在客户端初始化时调用一次。
	 *
	 * <p>用 MTR 的 {@link CustomResources#registerReloadListener}（本分支已有入口，
	 * 与本 mod 的字体/贴图缓存重载共用），资源包重载时自动刷新。</p>
	 */
	public static void register() {
		CustomResources.registerReloadListener(resourceManager -> reload());
	}

	/**
	 * 按元素类型 / 图标 id 取四边内边距与基准。
	 *
	 * <p>SPACE 恒为 0；ICON 取 {@code signs[iconId].padding} → 回退 {@code defaults.iconPadding}；
	 * BILINGUAL_GRID 恒为 {@link #DEFAULT_GRID_PADDING}；其余（文本类与箭头）取
	 * {@code defaults.textPadding}。</p>
	 */
	public static Padding paddingFor(@Nullable CRTSignElementType type, @Nullable String iconId) {
		if (type == CRTSignElementType.SPACE) {
			return Padding.SPACE;
		}
		if (type == CRTSignElementType.BILINGUAL_GRID) {
			return Padding.GRID_DEFAULT;
		}
		final Snapshot current = snapshot();
		if (type == CRTSignElementType.ICON) {
			final String id = iconId == null ? "" : iconId.trim();
			if (!id.isEmpty()) {
				final Padding configured = current.signPadding.get(id.toLowerCase(Locale.ROOT));
				if (configured != null) {
					return configured;
				}
			}
			return current.iconDefault;
		}
		return current.textDefault;
	}

	/** 该元素基准内边距的来源标签（只用于新建元素日志）。 */
	public static String sourceFor(@Nullable CRTSignElementType type, @Nullable String iconId) {
		return paddingFor(type, iconId).source;
	}

	/**
	 * 该标志在 {@code signs.json} 里**显式**配置的 {@code signs[].padding}；未配置返回 {@code null}。
	 *
	 * <p>与 {@link #paddingFor} 不同：这里**不回退** {@code defaults.iconPadding}。
	 * 「图标 + 文字」牌用它判断用户是否单独配过内边距——没配时调用方沿用旧渲染的硬编码值，
	 * 保证未配置的标志外观不变。</p>
	 */
	@Nullable
	public static Padding signPadding(@Nullable String signId) {
		if (signId == null || signId.trim().isEmpty()) {
			return null;
		}
		return snapshot().signPadding.get(signId.trim().toLowerCase(Locale.ROOT));
	}

	/**
	 * {@code defaults.textSignPadding}：带 {@code customText} 的标志拆出 BILINGUAL_TEXT 元素时的竖向基准内边距。
	 *
	 * <p>缺省 {@code null} = 未配置，调用方沿用旧硬编码值（0.15）；不读 {@code defaults.textPadding}，
	 * 否则带文字的标志会跟着普通文本元素一起变。非数字 / null 同样视为未配置。</p>
	 */
	@Nullable
	public static Padding textSignPadding() {
		return snapshot().textSignDefault;
	}

	/** 相邻自动内边距的折半比例（(0,1]，缺省 0.5）。 */
	public static float adjacentScale() {
		return snapshot().adjacentScale;
	}

	// ─── 资源重载 ────────────────────────────────────────────────────

	/** 资源重载回调：重新读取 signs.json 并整体替换快照；失败时降级到默认值（只告警一次）。 */
	public static void reload() {
		final ResourceManager resourceManager = resourceManager();
		if (resourceManager == null) {
			return;
		}
		try {
			snapshot = parse(resourceManager);
			loaded = true;
			lazyAttempted = true;
		} catch (Throwable throwable) {
			snapshot = Snapshot.DEFAULTS;
			loaded = true;
			lazyAttempted = true;
			warnOnce(throwable);
		}
	}

	private static void warnOnce(Throwable throwable) {
		if (warned) {
			return;
		}
		warned = true;
		com.Nanbin.Init.LOGGER.warn("Failed to read CRT sign padding config from {}; falling back to defaults "
				+ "(textPadding={}, iconPadding={}, adjacentScale={}): {}",
				SIGNS_ID, DEFAULT_TEXT_PADDING, DEFAULT_ICON_PADDING, DEFAULT_ADJACENT_SCALE, throwable.toString());
	}

	private static Snapshot snapshot() {
		if (!loaded) {
			lazyLoad();
		}
		return snapshot;
	}

	/**
	 * 惰性解析：万一重载监听注册晚于首次资源加载（例如元素在世界渲染前就被创建），
	 * 第一次查询时补读一次。资源还没就绪时静默跳过，等重载回调再来。
	 */
	private static void lazyLoad() {
		if (lazyAttempted) {
			return;
		}
		final ResourceManager resourceManager = resourceManager();
		if (resourceManager == null) {
			return;
		}
		lazyAttempted = true;
		try {
			snapshot = parse(resourceManager);
			loaded = true;
		} catch (Throwable ignored) {
			// 资源未就绪 / 文件缺失：保持默认值，不在这里告警
		}
	}

	@Nullable
	private static ResourceManager resourceManager() {
		try {
			final MinecraftClient client = MinecraftClient.getInstance();
			return client == null ? null : client.getResourceManager();
		} catch (Throwable ignored) {
			return null;
		}
	}

	// ─── 解析 ────────────────────────────────────────────────────────

	private static Snapshot parse(ResourceManager resourceManager) throws Exception {
		float textPadding = DEFAULT_TEXT_PADDING;
		float iconPadding = DEFAULT_ICON_PADDING;
		float adjacentScale = DEFAULT_ADJACENT_SCALE;
		// 可选键：未配置保持 null（= 调用方沿用旧硬编码文字内边距）
		Padding textSignPadding = null;
		boolean defaultsRead = false;
		final Map<String, Padding> signPadding = new LinkedHashMap<>();
		// getAllResources 按资源包优先级排列（高优先级在前）：第一个出现的定义生效
		final List<Resource> resources = resourceManager.getAllResources(SIGNS_ID);
		for (final Resource resource : resources) {
			try (InputStream stream = resource.getInputStream();
					InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
				final JsonElement parsed = JsonParser.parseReader(reader);
				if (parsed == null || !parsed.isJsonObject()) {
					continue;
				}
				final JsonObject root = parsed.getAsJsonObject();
				if (!defaultsRead && root.has("defaults") && root.get("defaults").isJsonObject()) {
					final JsonObject defaults = root.getAsJsonObject("defaults");
					textPadding = clampPadding(CRTSignElement.getFloat(defaults, "textPadding", textPadding));
					iconPadding = clampPadding(CRTSignElement.getFloat(defaults, "iconPadding", iconPadding));
					adjacentScale = clampScale(CRTSignElement.getFloat(defaults, "adjacentScale", adjacentScale));
					textSignPadding = readOptionalPadding(defaults, "textSignPadding");
					defaultsRead = true;
				}
				if (!root.has("signs") || !root.get("signs").isJsonArray()) {
					continue;
				}
				for (final JsonElement signElement : root.getAsJsonArray("signs")) {
					if (signElement == null || !signElement.isJsonObject()) {
						continue;
					}
					final JsonObject sign = signElement.getAsJsonObject();
					final String id = CRTSignElement.getString(sign, "id", "").trim();
					if (id.isEmpty() || !sign.has("padding") || sign.get("padding").isJsonNull()) {
						continue;
					}
					final String key = id.toLowerCase(Locale.ROOT);
					if (signPadding.containsKey(key)) {
						continue;
					}
					final Padding padding = readPadding(sign.get("padding"), iconPadding, id);
					if (padding != null) {
						signPadding.put(key, padding);
					}
				}
			}
		}
		return new Snapshot(textPadding, iconPadding, adjacentScale, textSignPadding, signPadding);
	}

	/** 可选标量键（如 {@code defaults.textSignPadding}）：缺失 / null / 非数字 → {@code null}（未配置）。 */
	@Nullable
	private static Padding readOptionalPadding(JsonObject object, String key) {
		if (!object.has(key)) {
			return null;
		}
		final JsonElement element = object.get(key);
		if (element == null || element.isJsonNull() || !element.isJsonPrimitive()
				|| !element.getAsJsonPrimitive().isNumber()) {
			return null;
		}
		return Padding.uniform(clampPadding(element.getAsFloat()), SOURCE_TEXT_SIGN);
	}

	@Nullable
	private static Padding readPadding(JsonElement element, float iconPadding, String signId) {
		final String source = "signs:" + signId;
		if (element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()) {
			return Padding.uniform(clampPadding(element.getAsFloat()), source);
		}
		if (!element.isJsonObject()) {
			return null;
		}
		final JsonObject object = element.getAsJsonObject();
		return new Padding(
				clampPadding(CRTSignElement.getFloat(object, "top", iconPadding)),
				clampPadding(CRTSignElement.getFloat(object, "right", iconPadding)),
				clampPadding(CRTSignElement.getFloat(object, "bottom", iconPadding)),
				clampPadding(CRTSignElement.getFloat(object, "left", iconPadding)),
				source);
	}

	/** 行高比例一律 clamp 到 [0,1]（NaN 视为 0）。 */
	private static float clampPadding(float value) {
		if (Float.isNaN(value)) {
			return 0.0F;
		}
		return Math.max(0.0F, Math.min(1.0F, value));
	}

	/** 折半比例限制在 (0,1]；非法值退回缺省 0.5。 */
	private static float clampScale(float value) {
		if (Float.isNaN(value) || value <= 0.0F) {
			return DEFAULT_ADJACENT_SCALE;
		}
		return Math.min(1.0F, value);
	}

	// ─── 不可变结构 ──────────────────────────────────────────────────

	/** 一个元素的四边内边距（行高比例）+ 基准 + 来源。 */
	public static final class Padding {
		private static final Padding SPACE = new Padding(0.0F, 0.0F, 0.0F, 0.0F, SOURCE_SPACE);
		/** 街道名称（BILINGUAL_GRID）固定 0.1；不随 signs.json 的 defaults 变化。 */
		private static final Padding GRID_DEFAULT = Padding.uniform(DEFAULT_GRID_PADDING, SOURCE_GRID);

		public final float top;
		public final float right;
		public final float bottom;
		public final float left;
		/** 相邻自动内边距的基准（四边最大值；四边等宽时就是该值）。 */
		public final float base;
		/** 来源：{@code signs:<id>} / {@code defaults.iconPadding} / {@code defaults.textPadding}。 */
		public final String source;

		private Padding(float top, float right, float bottom, float left, String source) {
			this.top = top;
			this.right = right;
			this.bottom = bottom;
			this.left = left;
			this.base = Math.max(Math.max(top, bottom), Math.max(left, right));
			this.source = source;
		}

		static Padding uniform(float value, String source) {
			return new Padding(value, value, value, value, source);
		}
	}

	/** 一次解析得到的不可变快照。 */
	private static final class Snapshot {
		static final Snapshot DEFAULTS = new Snapshot(DEFAULT_TEXT_PADDING, DEFAULT_ICON_PADDING,
				DEFAULT_ADJACENT_SCALE, null, new LinkedHashMap<>());

		final float adjacentScale;
		final Map<String, Padding> signPadding;
		final Padding textDefault;
		final Padding iconDefault;
		/** {@code defaults.textSignPadding}；{@code null} = 未配置（「图标 + 文字」牌沿用旧硬编码）。 */
		@Nullable
		final Padding textSignDefault;

		Snapshot(float textPadding, float iconPadding, float adjacentScale, @Nullable Padding textSignDefault,
				Map<String, Padding> signPadding) {
			this.textSignDefault = textSignDefault;
			this.adjacentScale = adjacentScale;
			this.signPadding = Collections.unmodifiableMap(new LinkedHashMap<>(signPadding));
			this.textDefault = Padding.uniform(textPadding, SOURCE_TEXT);
			this.iconDefault = Padding.uniform(iconPadding, SOURCE_ICON);
		}
	}
}
