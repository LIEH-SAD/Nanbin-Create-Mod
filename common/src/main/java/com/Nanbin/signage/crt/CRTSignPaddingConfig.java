package com.Nanbin.signage.crt;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.jetbrains.annotations.Nullable;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * {@code assets/nanbin/signs.json} 里的内边距配置（<b>本模组自用</b>）。
 *
 * <p>MTR 也用同一份 {@code signs.json} 加载告示牌（{@code CustomResourceLoader}），但只认
 * {@code id / textureResource / backgroundColor / customText / flipTexture / flipCustomText /
 * small / textColor / textSize / textBold} 这些既有键；本类只读新增的
 * {@code defaults} 与 {@code signs[].padding}，对 MTR 完全不可见。</p>
 *
 * <pre>
 * {
 *   "defaults": { "textPadding": 0.2, "iconPadding": 0.15, "adjacentScale": 0.5 },
 *   "signs": [ { "id": "nanbin_arrow", "padding": 0.1 }, ... ]
 * }
 * </pre>
 *
 * <p>四档语义：带文本元素 0.2、街道名称（BILINGUAL_GRID）0.1、纯图标 0.15、方向箭头 0.2；
 * 相邻侧 = 基准 × {@code adjacentScale}（0.5）。
 *
 * <p>所有值都是「行高比例」：0 = 无边距，1 = 一整行高。配置项统一 clamp 到 [0, 1]
 * （{@link CRTSignElement} 存档里左右内边距仍沿用旧的 [0, 8] clamp，导入旧开发数据不受影响；
 * 超过 1 倍行高在实际排版里没有意义）。</p>
 *
 * <p>解析失败时整体降级到默认值并<b>只告警一次</b>，绝不抛异常——否则资源重载会连累
 * 整个告示牌渲染。解析结果缓存在不可变快照里，渲染/编辑器线程可直接读。</p>
 */
public final class CRTSignPaddingConfig {

	/** 文本类元素的默认内边距基准（行高比例）：0.2 为实测最佳。 */
	public static final float DEFAULT_TEXT_PADDING = 0.2F;
	/** 纯图标（ICON）元素的默认内边距基准（行高比例）。 */
	public static final float DEFAULT_ICON_PADDING = 0.15F;
	/** 相邻侧折半比例（文本 0.2 × 0.5 = 0.1，图标 0.15 × 0.5 = 0.075）。 */
	public static final float DEFAULT_ADJACENT_SCALE = 0.5F;
	/** 新配置项的上限：1 = 一整行高。 */
	public static final float MAX_PADDING = 1.0F;
	/**
	 * {@code defaults.textSignPadding} 未配置时的哨兵值（NaN）。
	 *
	 * <p>「图标 + 文字」牌的文字元素在未配置时沿用 {@code CRTSignWithText} 里的硬编码竖向边距，
	 * 保证既有标志外观不变；只有 signs.json 显式写了这个键才会覆盖。</p>
	 */
	public static final float TEXT_SIGN_PADDING_UNSET = Float.NaN;

	/** 解析失败只告警一次（资源重载每帧都可能触发，不能刷屏）。 */
	private static final AtomicBoolean REPORTED_FAILURE = new AtomicBoolean();

	/** 当前配置快照；整体替换，读方无锁。 */
	private static volatile Snapshot snapshot = Snapshot.defaults();

	private CRTSignPaddingConfig() {
	}

	// ─── 不可变数据结构 ──────────────────────────────────────────────

	/** 四边内边距（行高比例）。 */
	public static final class Sides {
		public final float top;
		public final float right;
		public final float bottom;
		public final float left;

		Sides(float top, float right, float bottom, float left) {
			this.top = top;
			this.right = right;
			this.bottom = bottom;
			this.left = left;
		}

		/** 单值基准取四边最大值：{@code paddingBase} 只存一个 float。 */
		public float max() {
			return Math.max(Math.max(top, bottom), Math.max(left, right));
		}
	}

	/** 一个元素类型 / 标志解析出的内边距与来源（来源用于新建元素的日志）。 */
	public static final class Resolved {
		public final Sides sides;
		/** {@code signs:<id>} / {@code defaults.iconPadding} / {@code defaults.textPadding} / {@code type:<id>}。 */
		public final String source;

		Resolved(Sides sides, String source) {
			this.sides = sides;
			this.source = source;
		}

		public float base() {
			return sides.max();
		}
	}

	private static final class Snapshot {
		final float textPadding;
		final float iconPadding;
		final float adjacentScale;
		/** {@code defaults.textSignPadding}（「图标 + 文字」牌的文字竖向内边距）；{@link #TEXT_SIGN_PADDING_UNSET} = 未配置。 */
		final float textSignPadding;
		/** 标志 id（小写）→ 该标志作为 ICON 使用时的四边内边距。 */
		final Map<String, Sides> signPadding;

		Snapshot(float textPadding, float iconPadding, float adjacentScale, float textSignPadding,
				Map<String, Sides> signPadding) {
			this.textPadding = textPadding;
			this.iconPadding = iconPadding;
			this.adjacentScale = adjacentScale;
			this.textSignPadding = textSignPadding;
			this.signPadding = signPadding;
		}

		static Snapshot defaults() {
			return new Snapshot(DEFAULT_TEXT_PADDING, DEFAULT_ICON_PADDING, DEFAULT_ADJACENT_SCALE,
					TEXT_SIGN_PADDING_UNSET, Collections.<String, Sides>emptyMap());
		}
	}

	// ─── 读取（资源重载时调用） ──────────────────────────────────────

	/**
	 * 解析整份 {@code signs.json}：只读 {@code defaults} 与 {@code signs[].padding}，其余键忽略。
	 *
	 * <p>缺省容错：文件里没有 {@code defaults} 时保留上一次的值（首次即内置默认），
	 * 这样多个资源包的同名文件叠加读取不会互相清空。解析异常 → {@link #fail(Throwable)}。</p>
	 */
	public static void parse(@Nullable JsonElement root) {
		if (root == null || !root.isJsonObject()) {
			return;
		}
		try {
			final JsonObject json = root.getAsJsonObject();
			final Snapshot current = snapshot;
			float textPadding = current.textPadding;
			float iconPadding = current.iconPadding;
			float adjacentScale = current.adjacentScale;
			float textSignPadding = current.textSignPadding;
			if (json.has("defaults") && json.get("defaults").isJsonObject()) {
				final JsonObject defaults = json.getAsJsonObject("defaults");
				textPadding = clampPadding(getFloat(defaults, "textPadding", textPadding));
				iconPadding = clampPadding(getFloat(defaults, "iconPadding", iconPadding));
				adjacentScale = clampAdjacentScale(getFloat(defaults, "adjacentScale", adjacentScale));
				// 可选键：显式写了才覆盖「图标 + 文字」牌的竖向文字边距，未配置保持既有硬编码值
				if (defaults.has("textSignPadding") && !defaults.get("textSignPadding").isJsonNull()) {
					textSignPadding = clampPadding(getFloat(defaults, "textSignPadding", textSignPadding));
				}
			}
			final Map<String, Sides> perSign = new LinkedHashMap<>();
			if (json.has("signs") && json.get("signs").isJsonArray()) {
				final JsonArray signs = json.getAsJsonArray("signs");
				for (final JsonElement element : signs) {
					if (element == null || !element.isJsonObject()) {
						continue;
					}
					final JsonObject sign = element.getAsJsonObject();
					final String id = getString(sign, "id", "").trim().toLowerCase(Locale.ROOT);
					if (id.isEmpty() || !sign.has("padding") || sign.get("padding").isJsonNull()) {
						continue;
					}
					final Sides sides = parseSides(sign.get("padding"), iconPadding);
					if (sides != null) {
						perSign.put(id, sides);
					}
				}
			}
			snapshot = new Snapshot(textPadding, iconPadding, adjacentScale, textSignPadding,
					Collections.unmodifiableMap(perSign));
		} catch (Exception e) {
			fail(e);
		}
	}

	/**
	 * 同上，但直接从 JSON 文本解析。
	 *
	 * <p>MTR 用的是影子（shaded）gson，{@code Config.readResource(...)} 返回的是
	 * {@code org.mtr.libraries.com.google.gson.JsonElement}，与本 mod 使用的
	 * {@code com.google.gson.JsonElement} 类型不兼容，所以调用方先转字符串再进来。</p>
	 */
	public static void parseJson(@Nullable String json) {
		if (json == null || json.trim().isEmpty() || "null".equals(json.trim())) {
			return;
		}
		try {
			parse(com.google.gson.JsonParser.parseString(json));
		} catch (Exception e) {
			fail(e);
		}
	}

	/** 解析失败：整体回到默认值 + 只告警一次（不抛，避免资源重载链崩溃）。 */
	public static void fail(@Nullable Throwable error) {
		snapshot = Snapshot.defaults();
		if (REPORTED_FAILURE.compareAndSet(false, true)) {
			com.Nanbin.Init.LOGGER.warn("CRT sign padding config could not be parsed; falling back to defaults "
					+ "(text={}, icon={}, adjacent={}).", DEFAULT_TEXT_PADDING, DEFAULT_ICON_PADDING,
					DEFAULT_ADJACENT_SCALE, error);
		}
	}

	/** 手动回到内置默认值（测试/调试用）。 */
	public static void resetToDefaults() {
		snapshot = Snapshot.defaults();
	}

	// ─── 查询 ────────────────────────────────────────────────────────

	public static float textPadding() {
		return snapshot.textPadding;
	}

	public static float iconPadding() {
		return snapshot.iconPadding;
	}

	/** 相邻侧折半比例，保证落在 (0, 1]。 */
	public static float adjacentScale() {
		return snapshot.adjacentScale;
	}

	/**
	 * {@code defaults.textSignPadding}：新建「图标 + 文字」牌时文字元素的上/下内边距覆盖值（行高比例）。
	 *
	 * <p>未配置时返回 {@link #TEXT_SIGN_PADDING_UNSET}（NaN），调用方沿用既有硬编码 0.15，
	 * 未配置的标志外观因此完全不变。横向（左/右）内边距不由此键控制。</p>
	 */
	public static float textSignPadding() {
		return snapshot.textSignPadding;
	}

	/** 某个标志作为 ICON 使用时的四边内边距；未配置返回 null（调用方回退 {@link #iconPadding()}）。 */
	@Nullable
	public static Sides signPadding(@Nullable String signId) {
		if (signId == null || signId.isEmpty()) {
			return null;
		}
		return snapshot.signPadding.get(signId.trim().toLowerCase(Locale.ROOT));
	}

	/**
	 * 某类型元素新建时的四边内边距与来源。
	 *
	 * <p>四档基准（实测）：街道名称 {@code BILINGUAL_GRID} = 0.1，其它带文本元素 = 0.2，
	 * 纯图标 {@code ICON} = 0.15，方向箭头 {@code ARROW} = 0.2（与文本默认值相同，无需特例）。</p>
	 *
	 * <p>优先级：类型特例（SPACE / BILINGUAL_GRID）
	 * → ICON 的 {@code signs[].padding}（{@code iconId}）→ ICON 的 {@code defaults.iconPadding}
	 * → 其余文本类的 {@code defaults.textPadding}。</p>
	 */
	public static Resolved resolve(@Nullable CRTSignElementType type, @Nullable String iconId) {
		final CRTSignElementType safeType = type == null ? CRTSignElementType.SPACE : type;
		final Sides typeSides = typeSides(safeType);
		if (typeSides != null) {
			return new Resolved(typeSides, "type:" + safeType.id);
		}
		if (safeType == CRTSignElementType.ICON) {
			final Sides perSign = signPadding(iconId);
			if (perSign != null) {
				return new Resolved(perSign, "signs:" + iconId);
			}
			return new Resolved(uniform(snapshot.iconPadding), "defaults.iconPadding");
		}
		return new Resolved(uniform(snapshot.textPadding), "defaults.textPadding");
	}

	/**
	 * 类型特例：只有 SPACE（无内容）与 BILINGUAL_GRID（街道名称）需要偏离默认基准。
	 *
	 * <p>街道名称四边 0.1 为实测值；EXIT_INFO / ROUTE_INFO 等不再有特例，
	 * 统一走文本默认 {@link #DEFAULT_TEXT_PADDING}（0.2）。</p>
	 */
	@Nullable
	private static Sides typeSides(CRTSignElementType type) {
		switch (type) {
			case SPACE:
				return new Sides(0.0F, 0.0F, 0.0F, 0.0F);
			case BILINGUAL_GRID:
				// 街道名称：双层文字且字号最大，四边统一 0.1
				return new Sides(0.1F, 0.1F, 0.1F, 0.1F);
			default:
				return null;
		}
	}

	// ─── 解析工具 ────────────────────────────────────────────────────

	/** {@code padding} 支持数字（四边统一）或对象 {@code {"top":..,"right":..,"bottom":..,"left":..}}。 */
	@Nullable
	private static Sides parseSides(@Nullable JsonElement padding, float fallbackBase) {
		if (padding == null || padding.isJsonNull()) {
			return null;
		}
		if (padding.isJsonPrimitive()) {
			try {
				final float value = clampPadding(padding.getAsFloat());
				return new Sides(value, value, value, value);
			} catch (Exception ignored) {
				return null;
			}
		}
		if (!padding.isJsonObject()) {
			return null;
		}
		final JsonObject json = padding.getAsJsonObject();
		final float base = clampPadding(fallbackBase);
		return new Sides(
				clampPadding(getFloat(json, "top", base)),
				clampPadding(getFloat(json, "right", base)),
				clampPadding(getFloat(json, "bottom", base)),
				clampPadding(getFloat(json, "left", base)));
	}

	private static Sides uniform(float value) {
		final float clamped = clampPadding(value);
		return new Sides(clamped, clamped, clamped, clamped);
	}

	private static float clampPadding(float value) {
		if (Float.isNaN(value)) {
			return 0.0F;
		}
		return Math.max(0.0F, Math.min(MAX_PADDING, value));
	}

	/** 折半比例限定在 (0, 1]：≤0 视为缺省，>1 收到 1。 */
	private static float clampAdjacentScale(float value) {
		if (Float.isNaN(value) || value <= 0.0F) {
			return DEFAULT_ADJACENT_SCALE;
		}
		return Math.min(1.0F, value);
	}

	private static float getFloat(JsonObject json, String key, float fallback) {
		try {
			return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsFloat() : fallback;
		} catch (Exception ignored) {
			return fallback;
		}
	}

	static String getString(JsonObject json, String key, String fallback) {
		try {
			return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsString() : fallback;
		} catch (Exception ignored) {
			return fallback;
		}
	}
}
