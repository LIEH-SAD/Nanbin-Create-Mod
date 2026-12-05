package com.Nanbin.signage.crt;

import org.mtr.libraries.com.google.gson.JsonElement;
import org.mtr.libraries.com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * signs JSON 的「默认内边距」配置（{@code defaults} 与 {@code signs[].padding}）。
 *
 * <p>格式（只新增字段，既有字段名/类型不变，MTR 读同一份文件时会忽略这些键）：</p>
 * <pre>{@code
 * {
 *   "defaults": { "textPadding": 0.2, "iconPadding": 0.15, "adjacentScale": 0.5 },
 *   "signs": [
 *     { "id": "nanbin_arrow", "textureResource": "...", "padding": 0.1 }
 *   ]
 * }
 * }</pre>
 *
 * <ul>
 *   <li>{@code defaults.textPadding}：文本类元素（不含 ICON）的基准内边距，缺省 0.2；</li>
 *   <li>{@code defaults.iconPadding}：ICON 元素的基准内边距，缺省 0.15；</li>
 *   <li>{@code defaults.adjacentScale}：相邻侧折半比例，缺省 0.5，clamp 到 (0, 1]；</li>
 *   <li>{@code signs[].padding}：单个标志的基准覆盖（优先于 {@code iconPadding}），
 *       支持数字与 {@code {top,right,bottom,left}} 对象（对象取四边最大值作为元素基准，
 *       缺失的边用 {@code iconPadding} 补齐）。</li>
 * </ul>
 *
 * <p>由客户端资源重载（{@code CRTSignRegistry.reload()}）解析；解析失败时整份配置降级为默认值，
 * 且只告警一次。服务端没有资源重载，读到的就是默认值（元素尺寸只影响客户端渲染）。</p>
 */
public final class CRTSignPaddingConfig {

	/** 文本类元素基准内边距缺省值（行高比例）：实测 0.2（箭头同走该值）。 */
	public static final float DEFAULT_TEXT_PADDING = 0.2F;
	/** ICON 元素基准内边距缺省值（行高比例）：实测 0.15。 */
	public static final float DEFAULT_ICON_PADDING = 0.15F;
	/** 类型特例：街道名称（BILINGUAL_GRID）基准内边距（行高比例），实测 0.1。 */
	public static final float BILINGUAL_GRID_PADDING = 0.1F;
	/** 相邻侧折半比例缺省值。 */
	public static final float DEFAULT_ADJACENT_SCALE = 0.5F;
	/** 与元素内边距上限一致，避免配置写错把内容挤出牌面。 */
	public static final float MAX_PADDING = 8.0F;

	/** 标志 id（小写）→ 该标志的基准内边距。 */
	private static final Map<String, Float> SIGN_PADDINGS = new LinkedHashMap<>();

	private static float textPadding = DEFAULT_TEXT_PADDING;
	private static float iconPadding = DEFAULT_ICON_PADDING;
	private static float adjacentScale = DEFAULT_ADJACENT_SCALE;
	// defaults.textSignPadding：文字牌竖向边距覆盖；NaN = 未配置（沿用硬编码值）
	private static float textSignPadding = Float.NaN;
	private static boolean reportedFailure;

	private CRTSignPaddingConfig() {
	}

	/** 资源重载开始时调用：恢复默认值并清空单标志覆盖。 */
	public static synchronized void beginReload() {
		SIGN_PADDINGS.clear();
		textPadding = DEFAULT_TEXT_PADDING;
		iconPadding = DEFAULT_ICON_PADDING;
		adjacentScale = DEFAULT_ADJACENT_SCALE;
		textSignPadding = Float.NaN;
	}

	/**
	 * 解析一份 signs JSON（{@code signs.json} / {@code crt_signs.json} / 追加包）里的内边距配置。
	 *
	 * <p>多个资源包按读取顺序叠加：后读到的 {@code defaults} 覆盖前面的，单标志覆盖按 id 覆盖。</p>
	 */
	public static synchronized void accept(@Nullable JsonElement root) {
		if (root == null || !root.isJsonObject()) {
			return;
		}
		try {
			final JsonObject json = root.getAsJsonObject();
			if (json.has("defaults") && json.get("defaults").isJsonObject()) {
				final JsonObject defaults = json.getAsJsonObject("defaults");
				textPadding = readPadding(defaults, "textPadding", textPadding);
				iconPadding = readPadding(defaults, "iconPadding", iconPadding);
				// 可选键：显式写了才覆盖「图标 + 文字」牌的竖向文字边距，未配置保持 NaN（沿用硬编码）
				textSignPadding = readPadding(defaults, "textSignPadding", textSignPadding);
				adjacentScale = readScale(defaults);
			}
			if (json.has("signs") && json.get("signs").isJsonArray()) {
				for (final JsonElement element : json.getAsJsonArray("signs")) {
					if (!element.isJsonObject()) {
						continue;
					}
					final JsonObject sign = element.getAsJsonObject();
					final float value = readSignPadding(sign);
					if (!Float.isNaN(value)) {
						SIGN_PADDINGS.put(readId(sign), value);
					}
				}
			}
		} catch (Exception e) {
			reportFailure(e);
		}
	}

	/** 文本类元素的基准内边距。 */
	public static synchronized float textPadding() {
		return textPadding;
	}

	/**
	 * 按元素类型取基准内边距（新建元素用）：街道名称 {@link CRTSignElementType#BILINGUAL_GRID}
	 * 用 {@link #BILINGUAL_GRID_PADDING}（0.1），其余文本类与箭头走 {@link #textPadding()}（缺省 0.2）；
	 * ICON 由调用方按标志 id 走 {@link #paddingForIcon(String)}。
	 */
	public static synchronized float paddingForType(@Nullable CRTSignElementType type) {
		return type == CRTSignElementType.BILINGUAL_GRID ? BILINGUAL_GRID_PADDING : textPadding();
	}

	/** ICON 元素的基准内边距（不含单标志覆盖）。 */
	public static synchronized float iconPadding() {
		return iconPadding;
	}

	/** 相邻侧 = 基准 × 该比例。 */
	public static synchronized float adjacentScale() {
		return adjacentScale;
	}

	// 未配置返回 NaN，调用方沿用 CRTSignWithText 的硬编码 0.15；横向边距不由此键控制
	public static synchronized float textSignPadding() {
		return textSignPadding;
	}

	/** 文本类元素的基准来源（新建元素日志用）。 */
	public static String textPaddingSource() {
		return "defaults:text";
	}

	/** 指定图标标志的基准内边距：{@code signs[].padding} 优先，缺省回退 {@code iconPadding}。 */
	public static synchronized float paddingForIcon(@Nullable String iconId) {
		final Float override = iconId == null ? null : SIGN_PADDINGS.get(normalizeId(iconId));
		return override != null ? override : iconPadding;
	}

	/** 指定图标标志的基准来源（新建元素日志用）。 */
	public static synchronized String paddingSourceForIcon(@Nullable String iconId) {
		final String id = iconId == null ? "" : normalizeId(iconId);
		return SIGN_PADDINGS.containsKey(id) ? "signs:" + iconId : "defaults:icon";
	}

	// 该标志是否显式配了 signs[].padding（与 defaults.iconPadding 区分）
	public static synchronized boolean hasSignPadding(@Nullable String iconId) {
		return iconId != null && !iconId.trim().isEmpty() && SIGN_PADDINGS.containsKey(normalizeId(iconId));
	}

	// ─── 解析工具 ────────────────────────────────────────────────────

	private static String normalizeId(String id) {
		return id.trim().toLowerCase(Locale.ROOT);
	}

	private static String readId(JsonObject sign) {
		final JsonElement id = sign.get("id");
		return id == null || id.isJsonNull() ? "" : normalizeId(id.getAsString());
	}

	/** {@code signs[].padding}：数字或 {@code {top,right,bottom,left}}；无效返回 NaN。 */
	private static float readSignPadding(JsonObject sign) {
		final JsonElement padding = sign.get("padding");
		if (padding == null || padding.isJsonNull()) {
			return Float.NaN;
		}
		if (padding.isJsonPrimitive() && padding.getAsJsonPrimitive().isNumber()) {
			return sanitize(padding.getAsFloat(), Float.NaN);
		}
		if (!padding.isJsonObject()) {
			return Float.NaN;
		}
		final JsonObject sides = padding.getAsJsonObject();
		float max = 0.0F;
		boolean any = false;
		for (final String side : new String[]{"top", "right", "bottom", "left"}) {
			final JsonElement value = sides.get(side);
			if (value == null || value.isJsonNull() || !value.getAsJsonPrimitive().isNumber()) {
				continue;
			}
			max = any ? Math.max(max, value.getAsFloat()) : value.getAsFloat();
			any = true;
		}
		return any ? sanitize(max, Float.NaN) : Float.NaN;
	}

	private static float readPadding(JsonObject json, String key, float fallback) {
		final JsonElement value = json.get(key);
		if (value == null || value.isJsonNull() || !value.getAsJsonPrimitive().isNumber()) {
			return fallback;
		}
		return sanitize(value.getAsFloat(), fallback);
	}

	/** {@code adjacentScale} clamp 到 (0, 1]；缺失或非法时保留当前值。 */
	private static float readScale(JsonObject json) {
		final JsonElement value = json.get("adjacentScale");
		if (value == null || value.isJsonNull() || !value.getAsJsonPrimitive().isNumber()) {
			return adjacentScale;
		}
		final float parsed = value.getAsFloat();
		if (Float.isNaN(parsed)) {
			return adjacentScale;
		}
		return Math.max(0.01F, Math.min(1.0F, parsed));
	}

	/** 内边距合法区间 [0, MAX_PADDING]；NaN/负数/超限一律回退。 */
	private static float sanitize(float value, float fallback) {
		if (Float.isNaN(value) || value < 0.0F) {
			return fallback;
		}
		return Math.min(value, MAX_PADDING);
	}

	private static void reportFailure(Exception error) {
		if (reportedFailure) {
			return;
		}
		reportedFailure = true;
		com.Nanbin.Init.LOGGER.warn("signs.json padding config could not be parsed; using defaults ({})", error.toString());
	}
}
