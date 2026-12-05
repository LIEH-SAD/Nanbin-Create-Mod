package com.Nanbin.signage.crt;

import org.mtr.libraries.com.google.gson.JsonArray;
import org.mtr.libraries.com.google.gson.JsonElement;
import org.mtr.libraries.com.google.gson.JsonObject;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * CRT 导视牌上的一个元素（对应网页 JS 的 {@code Element}）。
 *
 * <p>字段与默认值对齐开源项目 CRT-Sign-Web-Editor 的 js/state.js
 * （{@code DEFAULT_PROPS} / {@code sanitizeElement}），并在此基础上增加了
 * <b>MTR 数据绑定</b>字段（{@link #binding} / {@link #bindingIds}），
 * 让文字、线路编号、车站名、出口编号等可以直接取自 MTR 模组的数据。</p>
 *
 * <p>内部颜色统一用不透明 ARGB int；JSON 序列化时写成网页端的 {@code #RRGGBB} / {@code #AARRGGBB}。</p>
 */
public final class CRTSignElement {

	/** Prevent malformed imported layouts from producing one warning on every render frame. */
	private static final Set<String> REPORTED_UNKNOWN_TYPES = Collections.synchronizedSet(new HashSet<>());
	private static final int MAX_REPORTED_UNKNOWN_TYPES = 128;
	/** 新建元素的日志去重（同类型/图标/基准只打印一次）。 */
	private static final Set<String> REPORTED_CREATED = Collections.synchronizedSet(new HashSet<>());
	/** 默认图标（网页 icons.js 的首个服务设施图标）。 */
	private static final String DEFAULT_ICON = "elevator";

	private static void reportUnknownType(@Nullable String rawType) {
		final String normalized = rawType == null ? "" : rawType.trim().toLowerCase(Locale.ROOT).replace('_', '-');
		final String key = normalized.length() > 64 ? normalized.substring(0, 64) : normalized;
		synchronized (REPORTED_UNKNOWN_TYPES) {
			if (REPORTED_UNKNOWN_TYPES.size() >= MAX_REPORTED_UNKNOWN_TYPES || !REPORTED_UNKNOWN_TYPES.add(key)) {
				return;
			}
		}
		com.Nanbin.Init.LOGGER.warn("CRT sign element with unknown type '{}' was ignored", key);
	}

	// ─── 网页端对齐的枚举 ────────────────────────────────────────────

	/** 元素在行内的对齐（固定宽度模式生效），对应网页 {@code elementAlign}。 */
	public enum ElementAlign {
		LEFT("left"), CENTER("center"), RIGHT("right");

		public final String id;

		ElementAlign(String id) {
			this.id = id;
		}

		public static ElementAlign fromId(@Nullable String id) {
			if (id != null) {
				for (final ElementAlign value : values()) {
					if (value.id.equals(id.toLowerCase(Locale.ROOT))) {
						return value;
					}
				}
			}
			return LEFT;
		}
	}

	/** 文字内容对齐，对应网页的 {@code align}（双语文本为 left/center/right，number-line/text-line/exit 只有 left/right）。 */
	public enum TextAlign {
		LEFT("left"), CENTER("center"), RIGHT("right");

		public final String id;

		TextAlign(String id) {
			this.id = id;
		}

		public static TextAlign fromId(@Nullable String id, TextAlign fallback) {
			if (id != null) {
				for (final TextAlign value : values()) {
					if (value.id.equals(id.toLowerCase(Locale.ROOT))) {
						return value;
					}
				}
			}
			return fallback;
		}
	}

	/** 箭头方向（网页为 up/down/left/right 与四个斜向）。 */
	public enum ArrowDirection {
		UP("up"), DOWN("down"), LEFT("left"), RIGHT("right"),
		LEFT_UP("left-up"), RIGHT_UP("right-up"), RIGHT_DOWN("right-down"), LEFT_DOWN("left-down");

		public final String id;

		ArrowDirection(String id) {
			this.id = id;
		}

		public static ArrowDirection fromId(@Nullable String id) {
			if (id != null) {
				for (final ArrowDirection value : values()) {
					if (value.id.equals(id.toLowerCase(Locale.ROOT))) {
						return value;
					}
				}
			}
			return LEFT;
		}
	}

	/**
	 * 元素内容与 MTR 模组数据的绑定方式（本 mod 扩展，网页端没有）。
	 * {@link #NONE} 表示使用元素自身的字面文本/颜色。
	 */
	public enum DataBinding {
		/** 字面内容（默认）。 */
		NONE("none"),
		/** 绑定一条线路：{@code bindingIds[0]} = 线路颜色，取线路名（中|英）。 */
		ROUTE_NAME("route_name"),
		/** 绑定一条线路：取线路编号（如 1、环线、S1）。 */
		ROUTE_NUMBER("route_number"),
		/** 多条线路（线路色条/数字条/多线换乘）：{@code bindingIds} 依次为线路颜色。 */
		ROUTE_LINES("route_lines"),
		/** 绑定车站：{@code bindingIds} 为车站 id，渲染时合并为多站名（换乘站样式）。 */
		STATION("station"),
		/** 绑定出口：{@code bindingIds} 为出口 id，取出口字母（如 A/B/C）。 */
		EXIT("exit"),
		/** 绑定站台：{@code bindingIds} 为站台 id，取站台名/编号。 */
		PLATFORM("platform"),
		/** 下一站：需要线路上下文，{@code bindingIds[0]} 为站台 id。 */
		NEXT_STATION("next_station"),
		/** 上一站：{@code bindingIds[0]} 为站台 id。 */
		PREV_STATION("prev_station");

		public final String id;

		DataBinding(String id) {
			this.id = id;
		}

		public static DataBinding fromId(@Nullable String id) {
			if (id != null) {
				for (final DataBinding value : values()) {
					if (value.id.equals(id.toLowerCase(Locale.ROOT))) {
						return value;
					}
				}
			}
			return NONE;
		}
	}

	// ─── 通用字段 ────────────────────────────────────────────────────

	public String id = newId();
	public CRTSignElementType type = CRTSignElementType.SPACE;
	/** 内容颜色（文字、箭头、图标线条等）。 */
	public int color = 0xFF000000;
	/** 元素自身背景色；null = 透明。 */
	@Nullable
	public Integer backgroundColor;
	/** 行内对齐（固定宽度模式）。 */
	public ElementAlign elementAlign = ElementAlign.LEFT;
	/** 相邻自动内边距开关（网页 paddingAuto）。 */
	public boolean paddingAuto = true;
	/** 内边距，单位为行高比例（网页 padding 语义）。 */
	public float paddingTop = CRTSignPaddingConfig.DEFAULT_TEXT_PADDING;
	public float paddingRight = CRTSignPaddingConfig.DEFAULT_TEXT_PADDING;
	public float paddingBottom = CRTSignPaddingConfig.DEFAULT_TEXT_PADDING;
	public float paddingLeft = CRTSignPaddingConfig.DEFAULT_TEXT_PADDING;
	/**
	 * 内边距基准（行高比例）：相邻自动内边距按「空侧 = 基准、相邻侧 = 基准 × adjacentScale」换算。
	 *
	 * <p>文本类元素（含箭头）取 signs JSON 的 {@code defaults.textPadding}（缺省 0.2），
	 * 街道名称 {@code BILINGUAL_GRID} 为唯一类型特例（0.1）；ICON 取
	 * {@code signs[].padding} → {@code defaults.iconPadding}。
	 * 见 {@link CRTSignPaddingConfig#paddingForType}。</p>
	 */
	public float paddingBase = CRTSignPaddingConfig.DEFAULT_TEXT_PADDING;

	// ─── 文本类 ──────────────────────────────────────────────────────

	public String textZh = "";
	public String textEn = "";
	public String text = "";
	public boolean bold = false;
	public TextAlign align = TextAlign.CENTER;

	// ─── 箭头 ────────────────────────────────────────────────────────

	public ArrowDirection arrowDirection = ArrowDirection.LEFT;
	/** 箭头粗细相对内容尺寸的比例（0.05~0.95）。 */
	public float thicknessRatio = 0.25F;

	// ─── 线路条（number-line / text-line） ───────────────────────────

	/** number-line 的多条线路（字面内容；绑定 ROUTE_LINES 时用 MTR 数据覆盖）。 */
	public final List<LineItem> lines = new ArrayList<>();
	public int textColor = 0xFF000000;
	/** text-line 的线路名是否下沉显示（与「线」组合）。 */
	public boolean nameSink = true;
	/** text-line 的贯穿色条颜色。 */
	public int blockColor = 0xFFF2A900;

	// ─── 出入口 ──────────────────────────────────────────────────────

	public String code = "1";

	// ─── 出口信息（EXIT_INFO，本 mod 扩展） ─────────────────────────

	/**
	 * 是否显示箭头（EXIT_INFO）：方向复用 {@link #arrowDirection}、粗细复用
	 * {@link #thicknessRatio}，关闭后编号/标签/目的地整体左移。
	 */
	public boolean showArrow = true;

	// ─── 双层文字（BILINGUAL_GRID，本 mod 扩展） ─────────────────────

	/** 多组「中文上 / 英文下」文字；按 {@link #gridRows} 排成 1 层或 2 层。 */
	public final List<BilingualItem> bilingualItems = new ArrayList<>();
	/** 层数：1 = 单层，2 = 双层（标准出口牌的街道名称是双层排布）。 */
	public int gridRows = 2;
	/** 字号比例（0.4~2.0，默认 1）；在标准比例算出的字号上再乘这个系数，供用户微调。 */
	public float textScale = 1.0F;

	// ─── 空白 ────────────────────────────────────────────────────────

	/** 空白占位宽度 = 行高 × 该比例。 */
	public float widthRatio = 0.5F;

	// ─── 图标 ────────────────────────────────────────────────────────

	/** 服务设施图标 id（crtsign:... 由渲染端映射到贴图），网页端图标清单见 js/icons.js。 */
	public String icon = "elevator";
	/** 图标旋转角度：-90 / 0 / 90 / 180。 */
	public int rotation = 0;
	/** 图标重着色（把贴图的矢量部分替换成该颜色）；null = 保持原贴图颜色。 */
	@Nullable
	public Integer iconColor;

	// ─── MTR 数据绑定（本 mod 扩展） ──────────────────────────────────

	public DataBinding binding = DataBinding.NONE;
	/** 绑定目标 id：线路颜色（有符号 int 扩展为 long）、车站 id、出口 id、站台 id 等。 */
	public final List<Long> bindingIds = new ArrayList<>();

	// ─── 构造与工厂 ──────────────────────────────────────────────────

	public CRTSignElement() {
	}

	public CRTSignElement(CRTSignElementType type) {
		this.type = type;
		applyDefaults(type, true);
	}

	private static String newId() {
		return UUID.randomUUID().toString().replace("-", "");
	}

	/** 按网页 DEFAULT_PROPS 填充默认值（保留 id/type）。 */
	public void applyDefaults(CRTSignElementType type) {
		applyDefaults(type, false);
	}

	/**
	 * 填充默认值。
	 *
	 * @param created 是否由「新建元素」触发：true 时打印一次创建日志（同类型/图标/基准只打印一次）
	 */
	private void applyDefaults(CRTSignElementType type, boolean created) {
		this.type = type;
		color = 0xFF000000;
		backgroundColor = null;
		elementAlign = ElementAlign.LEFT;
		paddingAuto = type != CRTSignElementType.SPACE;
		// 图标先归位，ICON 的基准内边距要按标志 id 查 signs JSON（见 CRTSignPaddingConfig）
		icon = DEFAULT_ICON;
		rotation = 0;
		iconColor = null;
		// 四档基准（实测）：街道名称 0.1、其余文本/箭头 0.2、纯图标 0.15、空白 0
		final float basePadding = type == CRTSignElementType.SPACE ? 0.0F
				: type == CRTSignElementType.ICON ? CRTSignPaddingConfig.paddingForIcon(icon)
				: CRTSignPaddingConfig.paddingForType(type);
		paddingBase = basePadding;
		paddingTop = paddingRight = paddingBottom = paddingLeft = basePadding;
		textZh = "";
		textEn = "";
		text = "";
		bold = false;
		align = TextAlign.CENTER;
		arrowDirection = ArrowDirection.LEFT;
		thicknessRatio = 0.25F;
		lines.clear();
		textColor = 0xFF000000;
		nameSink = true;
		blockColor = 0xFFF2A900;
		code = "1";
		widthRatio = 0.5F;
		showArrow = true;
		bilingualItems.clear();
		gridRows = 2;
		textScale = 1.0F;
		binding = DataBinding.NONE;
		bindingIds.clear();
		switch (type) {
			case BILINGUAL_TEXT:
			case SMALL_BILINGUAL_TEXT:
				textZh = "站名";
				textEn = "Station";
				break;
			case BIG_NUMBER:
				text = "1";
				bold = true;
				break;
			case NUMBER_LINE:
				lines.add(new LineItem("1", 0xFFE4002B));
				align = TextAlign.LEFT;
				bold = true;
				break;
			case TEXT_LINE:
				text = "环";
				textEn = "Loop Line";
				align = TextAlign.LEFT;
				break;
			case ENTRANCE:
				code = "1";
				bold = true;
				break;
			case EXIT:
				code = "1";
				align = TextAlign.LEFT;
				bold = true;
				// 出口底色固定为网页 EXIT_COLOR（#F7D917），不允许改色
				backgroundColor = 0xFFF7D917;
				break;
			case EXIT_INFO:
				// 出口信息条：箭头默认向上（参考图），标签默认「出口 / Exit」，
				// 编号/目的地由 MTR 出口数据解析（未绑定时回退 EXIT 样式）
				code = "1";
				align = TextAlign.LEFT;
				bold = true;
				arrowDirection = ArrowDirection.UP;
				textZh = "出口";
				textEn = "Exit";
				backgroundColor = 0xFFF7D917;
				// 内边距走文本默认 0.2（实测取消了 0.05/0.1 特例）
				binding = DataBinding.EXIT;
				break;
			case ROUTE_INFO:
				// 线路信息条：多条线路并排（颜色竖条 + 编号），右侧「号线 / Line」标签
				textZh = "号线";
				textEn = "Line";
				color = 0xFF221F1F;
				align = TextAlign.LEFT;
				binding = DataBinding.ROUTE_LINES;
				lines.clear();
				lines.add(new LineItem("1", 0xFFEE3C3E));
				lines.add(new LineItem("3", 0xFF0066B1));
				bold = true;
				// 内边距走文本默认 0.2（实测取消了 0.1/0.05 特例）
				break;
			case BILINGUAL_GRID:
				// 双层文字：默认两组「街道名称 / Street」；基准由类型特例给 0.1（见 CRTSignPaddingConfig）
				bilingualItems.add(new BilingualItem("街道名称", "Street"));
				bilingualItems.add(new BilingualItem("街道名称", "Street"));
				align = TextAlign.LEFT;
				break;

			default:
				break;
		}
		if (created && type != CRTSignElementType.ICON) {
			// ICON 的图标在构造之后才由 setIcon 决定，它的创建日志统一由 setIcon 打印
			logCreated(type.id, CRTSignPaddingConfig.textPaddingSource());
		}
	}

	/**
	 * 统一设置图标（ICON 元素）：换图标即重算基准内边距；自动内边距模式下四边同步跟到新基准。
	 *
	 * <p>手动改过内边距（paddingAuto = false）的元素只更新基准、不动四边，避免覆盖用户调整。</p>
	 */
	public void setIcon(@Nullable String iconId) {
		icon = iconId == null || iconId.trim().isEmpty() ? DEFAULT_ICON : iconId.trim();
		paddingBase = CRTSignPaddingConfig.paddingForIcon(icon);
		if (paddingAuto && type == CRTSignElementType.ICON) {
			paddingTop = paddingRight = paddingBottom = paddingLeft = paddingBase;
		}
		logCreated(CRTSignElementType.ICON.id, CRTSignPaddingConfig.paddingSourceForIcon(icon));
	}

	/** 新建元素的调试日志：同「类型 + 图标 + 基准」只打印一次，避免刷屏。 */
	private void logCreated(String typeId, String source) {
		final String key = typeId + "|" + icon + "|" + round4(paddingBase) + "|" + source;
		synchronized (REPORTED_CREATED) {
			if (REPORTED_CREATED.size() >= MAX_REPORTED_UNKNOWN_TYPES || !REPORTED_CREATED.add(key)) {
				return;
			}
		}
		com.Nanbin.Init.LOGGER.info("CRT element created type={} icon={} basePadding={} source={}",
				typeId, type == CRTSignElementType.ICON ? icon : "-", Float.toString(round4(paddingBase)), source);
	}

	/** 复制一份（深拷贝，剪贴板/撤销用）；JSON 往返异常时回退到按类型重建，绝不返回 null。 */
	public CRTSignElement copy() {
		CRTSignElement copy = null;
		try {
			copy = fromJson(toJson());
		} catch (Throwable ignored) {
		}
		if (copy == null) {
			final CRTSignElementType safeType = type == null ? CRTSignElementType.SPACE : type;
			copy = new CRTSignElement(safeType);
		}
		copy.id = newId();
		return copy;
	}

	// ─── JSON ────────────────────────────────────────────────────────

	public JsonObject toJson() {
		final JsonObject json = new JsonObject();
		json.addProperty("id", id == null || id.isEmpty() ? newId() : id);
		json.addProperty("type", type.id);
		final JsonObject props = new JsonObject();
		json.add("props", props);

		props.addProperty("color", toHex(color));
		if (backgroundColor != null) {
			props.addProperty("backgroundColor", toHex(backgroundColor));
		}
		props.addProperty("elementAlign", elementAlign.id);
		props.addProperty("paddingAuto", paddingAuto);
		final JsonObject padding = new JsonObject();
		padding.addProperty("top", round4(paddingTop));
		padding.addProperty("right", round4(paddingRight));
		padding.addProperty("bottom", round4(paddingBottom));
		padding.addProperty("left", round4(paddingLeft));
		props.add("padding", padding);
		props.addProperty("paddingBase", round4(paddingBase));

		switch (type) {
			case ARROW:
				props.addProperty("direction", arrowDirection.id);
				props.addProperty("thicknessRatio", round4(thicknessRatio));
				break;
			case BILINGUAL_TEXT:
			case SMALL_BILINGUAL_TEXT:
				props.addProperty("textZh", textZh);
				props.addProperty("textEn", textEn);
				props.addProperty("align", align.id);
				break;
			case BIG_NUMBER:
				props.addProperty("text", text);
				break;
			case NUMBER_LINE:
				props.addProperty("textColor", toHex(textColor));
				props.addProperty("align", align == TextAlign.RIGHT ? "right" : "left");
				final JsonArray linesJson = new JsonArray();
				for (final LineItem item : lines) {
					linesJson.add(item.toJson());
				}
				props.add("lines", linesJson);
				break;
			case TEXT_LINE:
				props.addProperty("text", text);
				props.addProperty("textEn", textEn);
				props.addProperty("nameSink", nameSink);
				props.addProperty("blockColor", toHex(blockColor));
				props.addProperty("textColor", toHex(textColor));
				props.addProperty("align", align == TextAlign.RIGHT ? "right" : "left");
				break;
			case ENTRANCE:
			case EXIT:
				props.addProperty("code", code);
				if (type == CRTSignElementType.EXIT) {
					props.addProperty("align", align == TextAlign.RIGHT ? "right" : "left");
				}
				break;
			case EXIT_INFO:
				// 标签文本（textZh/textEn）+ 编号回退值 + 箭头设置（本 mod 扩展字段）
				props.addProperty("textZh", textZh);
				props.addProperty("textEn", textEn);
				props.addProperty("code", code);
				props.addProperty("direction", arrowDirection.id);
				props.addProperty("thicknessRatio", round4(thicknessRatio));
				props.addProperty("showArrow", showArrow);
				break;
			case ROUTE_INFO:
				props.addProperty("textZh", textZh);
				props.addProperty("textEn", textEn);
				final JsonArray routeInfoLines = new JsonArray();
				for (final LineItem item : lines) {
					routeInfoLines.add(item.toJson());
				}
				props.add("lines", routeInfoLines);
				break;
			case SPACE:
				props.addProperty("widthRatio", round4(widthRatio));
				break;
			case ICON:
				props.addProperty("icon", icon);
				props.addProperty("rotation", rotation);
				if (iconColor != null) {
					props.addProperty("iconColor", String.format(java.util.Locale.ROOT, "#%08X", iconColor));
				}
				break;
			case BILINGUAL_GRID: {
				// 双层文字：层数 + 字号比例 + 多组中英文字
				props.addProperty("gridRows", gridRows);
				props.addProperty("textScale", round4(textScale));
				final JsonArray gridItemsJson = new JsonArray();
				for (final BilingualItem item : bilingualItems) {
					gridItemsJson.add(item.toJson());
				}
				props.add("items", gridItemsJson);
				break;
			}
			default:
				break;
		}

		// 粗体开关：双语文字 / 大字 / 数字 / 线路信息都支持（旧 JSON 没有该字段时按各类型默认值）
		switch (type) {
			case BILINGUAL_TEXT:
			case SMALL_BILINGUAL_TEXT:
			case BIG_NUMBER:
			case NUMBER_LINE:
			case TEXT_LINE:
			case ENTRANCE:
			case EXIT:
			case EXIT_INFO:
			case ROUTE_INFO:
			case BILINGUAL_GRID:
				props.addProperty("bold", bold);
				break;
			default:
				break;
		}

		// MTR 绑定（网页端会忽略这些额外字段，导出到网页项目仍可打开）
		if (binding != DataBinding.NONE) {
			props.addProperty("mtrBinding", binding.id);
			final JsonArray idsJson = new JsonArray();
			for (final long value : bindingIds) {
				idsJson.add(value);
			}
			props.add("mtrBindingIds", idsJson);
		}
		return json;
	}

	/** 解析并修补单个元素；未知类型返回 null（与网页 sanitizeElement 一致）。 */
	@Nullable
	public static CRTSignElement fromJson(@Nullable JsonElement element) {
		if (element == null || !element.isJsonObject()) {
			return null;
		}
		final JsonObject json = element.getAsJsonObject();
		final String rawType = getString(json, "type", "");
		final CRTSignElementType type = CRTSignElementType.fromId(rawType);
		if (type == null) {
			reportUnknownType(rawType);
			return null;
		}
		final CRTSignElement result = new CRTSignElement(type);
		final String savedId = getString(json, "id", "");
		if (!savedId.isEmpty()) {
			result.id = savedId;
		}
		final JsonObject props = json.has("props") && json.get("props").isJsonObject() ? json.getAsJsonObject("props") : new JsonObject();

		result.color = parseColor(getString(props, "color", "#000000"), 0xFF000000);
		if (props.has("backgroundColor") && !props.get("backgroundColor").isJsonNull()) {
			result.backgroundColor = parseColor(getString(props, "backgroundColor", ""), null);
		}
		result.elementAlign = ElementAlign.fromId(getString(props, "elementAlign", "left"));
		if (props.has("paddingAuto")) {
			result.paddingAuto = props.get("paddingAuto").getAsBoolean();
		}
		if (props.has("padding") && props.get("padding").isJsonObject()) {
			final JsonObject padding = props.getAsJsonObject("padding");
			result.paddingTop = clamp(getFloat(padding, "top", result.paddingTop), 0.0F, 1.0F);
			result.paddingRight = clamp(getFloat(padding, "right", result.paddingRight), 0.0F, 8.0F);
			result.paddingBottom = clamp(getFloat(padding, "bottom", result.paddingBottom), 0.0F, 1.0F);
			result.paddingLeft = clamp(getFloat(padding, "left", result.paddingLeft), 0.0F, 8.0F);
		}
		if (props.has("paddingBase") && !props.get("paddingBase").isJsonNull()) {
			result.paddingBase = clamp(getFloat(props, "paddingBase", result.paddingBase), 0.0F, CRTSignPaddingConfig.MAX_PADDING);
		} else {
			// 旧存档没有 paddingBase：按现有四边最大值推断，保证旧布局的自动内边距不变形
			result.paddingBase = inferPaddingBase(result);
		}

		switch (type) {
			case ARROW:
				result.arrowDirection = ArrowDirection.fromId(getString(props, "direction", "left"));
				result.thicknessRatio = clamp(getFloat(props, "thicknessRatio", 0.25F), 0.05F, 0.95F);
				break;
			case BILINGUAL_TEXT:
			case SMALL_BILINGUAL_TEXT:
				result.textZh = getString(props, "textZh", "站名");
				result.textEn = getString(props, "textEn", "Station");
				result.align = TextAlign.fromId(getString(props, "align", "center"), TextAlign.CENTER);
				break;
			case BIG_NUMBER:
				result.text = getString(props, "text", "1");
				break;
			case NUMBER_LINE:
				result.textColor = parseColor(getString(props, "textColor", "#000000"), 0xFF000000);
				result.align = TextAlign.fromId(getString(props, "align", "left"), TextAlign.LEFT);
				if (result.align == TextAlign.CENTER) {
					result.align = TextAlign.LEFT;
				}
				result.lines.clear();
				if (props.has("lines") && props.get("lines").isJsonArray()) {
					for (final JsonElement item : props.getAsJsonArray("lines")) {
						final LineItem line = LineItem.fromJson(item);
						if (line != null) {
							result.lines.add(line);
						}
					}
				}
				if (result.lines.isEmpty() && result.binding == DataBinding.NONE) {
					result.lines.add(new LineItem("1", 0xFFE4002B));
				}
				break;
			case TEXT_LINE:
				result.text = getString(props, "text", "环");
				result.textEn = getString(props, "textEn", "Loop Line");
				result.nameSink = !props.has("nameSink") || props.get("nameSink").getAsBoolean();
				result.blockColor = parseColor(getString(props, "blockColor", "#F2A900"), 0xFFF2A900);
				result.textColor = parseColor(getString(props, "textColor", "#000000"), 0xFF000000);
				result.align = TextAlign.fromId(getString(props, "align", "left"), TextAlign.LEFT);
				if (result.align == TextAlign.CENTER) {
					result.align = TextAlign.LEFT;
				}
				break;
			case ENTRANCE:
				result.code = getString(props, "code", "1");
				break;
			case EXIT:
				result.code = getString(props, "code", "1");
				result.align = TextAlign.fromId(getString(props, "align", "left"), TextAlign.LEFT);
				// 出口底色固定出口黄（网页 sanitizeElement 强制）
				result.backgroundColor = 0xFFF7D917;
				break;
			case EXIT_INFO:
				// 标签文本可编辑（默认「出口 / Exit」）；编号只在未绑定出口时作为回退显示
				result.textZh = getString(props, "textZh", "出口");
				result.textEn = getString(props, "textEn", "Exit");
				result.code = getString(props, "code", "1");
				result.arrowDirection = ArrowDirection.fromId(getString(props, "direction", "up"));
				result.thicknessRatio = clamp(getFloat(props, "thicknessRatio", 0.25F), 0.05F, 0.95F);
				result.showArrow = getBoolean(props, "showArrow", true);
				result.align = TextAlign.LEFT;
				break;
			case ROUTE_INFO:
				result.textZh = getString(props, "textZh", "号线");
				result.textEn = getString(props, "textEn", "Line");
				result.lines.clear();
				if (props.has("lines") && props.get("lines").isJsonArray()) {
					for (final JsonElement item : props.getAsJsonArray("lines")) {
						final LineItem line = LineItem.fromJson(item);
						if (line != null) {
							result.lines.add(line);
						}
					}
				}
				if (result.lines.isEmpty()) {
					result.lines.add(new LineItem("1", 0xFFEE3C3E));
					result.lines.add(new LineItem("3", 0xFF0066B1));
				}
				result.align = TextAlign.LEFT;
				break;
			case SPACE:
				result.widthRatio = clamp(getFloat(props, "widthRatio", 0.5F), 0.0F, 8.0F);
				result.paddingAuto = false;
				break;
			case ICON:
				result.icon = getString(props, "icon", "elevator");
				final int rotation = getInt(props, "rotation", 0);
				result.rotation = rotation == -90 || rotation == 0 || rotation == 90 || rotation == 180 ? rotation : 0;
				result.iconColor = parseColorNullable(getString(props, "iconColor", ""));
				break;
			case BILINGUAL_GRID:
				result.gridRows = getInt(props, "gridRows", 2) >= 2 ? 2 : 1;
				result.textScale = clamp(getFloat(props, "textScale", 1.0F), 0.4F, 2.0F);
				result.bilingualItems.clear();
				if (props.has("items") && props.get("items").isJsonArray()) {
					for (final JsonElement item : props.getAsJsonArray("items")) {
						final BilingualItem bilingualItem = BilingualItem.fromJson(item);
						if (bilingualItem != null) {
							result.bilingualItems.add(bilingualItem);
						}
					}
				}
				if (result.bilingualItems.isEmpty()) {
					result.bilingualItems.add(new BilingualItem("街道名称", "Street"));
				}
				result.align = TextAlign.LEFT;
				break;
			default:
				break;
		}

		// 粗体开关：显式写了才覆盖各类型默认值（旧 JSON 保持原样）
		if (props.has("bold")) {
			result.bold = props.get("bold").getAsBoolean();
		}

		result.binding = DataBinding.fromId(getString(props, "mtrBinding", "none"));
		if (props.has("mtrBindingIds") && props.get("mtrBindingIds").isJsonArray()) {
			for (final JsonElement idElement : props.getAsJsonArray("mtrBindingIds")) {
				try {
					result.bindingIds.add(idElement.getAsLong());
				} catch (Exception ignored) {
				}
			}
		}
		return result;
	}

	// ─── 工具 ────────────────────────────────────────────────────────

	/** 是否支持内容对齐（网页 CONTENT_ALIGN_TYPES）。 */
	public boolean supportsContentAlign() {
		return type == CRTSignElementType.NUMBER_LINE || type == CRTSignElementType.TEXT_LINE || type == CRTSignElementType.EXIT;
	}

	/** 是否使用字面文本（用于属性面板决定是否显示文本输入框）。 */
	public boolean hasEditableText() {
		return type == CRTSignElementType.BILINGUAL_TEXT || type == CRTSignElementType.SMALL_BILINGUAL_TEXT
				|| type == CRTSignElementType.BIG_NUMBER || type == CRTSignElementType.TEXT_LINE;
	}

	/** 「双层文字」里的一组文字（中文行 + 英文行）。 */
	public static final class BilingualItem {
		public String zh;
		public String en;

		public BilingualItem() {
			this("", "");
		}

		public BilingualItem(String zh, String en) {
			this.zh = zh == null ? "" : zh;
			this.en = en == null ? "" : en;
		}

		public JsonObject toJson() {
			final JsonObject json = new JsonObject();
			json.addProperty("zh", zh);
			json.addProperty("en", en);
			return json;
		}

		@Nullable
		public static BilingualItem fromJson(@Nullable JsonElement element) {
			if (element == null || !element.isJsonObject()) {
				return null;
			}
			final JsonObject json = element.getAsJsonObject();
			return new BilingualItem(getString(json, "zh", ""), getString(json, "en", ""));
		}
	}

	/** number-line 的一条线路（颜色 + 编号）。 */
	public static final class LineItem {
		public String number;
		public int color;

		public LineItem(String number, int color) {
			this.number = number;
			this.color = color;
		}

		public JsonObject toJson() {
			final JsonObject json = new JsonObject();
			json.addProperty("number", number == null ? "" : number);
			json.addProperty("color", toHex(color));
			return json;
		}

		@Nullable
		public static LineItem fromJson(@Nullable JsonElement element) {
			if (element == null || !element.isJsonObject()) {
				return null;
			}
			final JsonObject json = element.getAsJsonObject();
			return new LineItem(getString(json, "number", ""), parseColor(getString(json, "color", "#424A52"), 0xFF424A52));
		}
	}

	// ─── 颜色/数值工具 ───────────────────────────────────────────────

	/** 解析 #RRGGBB / #AARRGGBB（# 可省）为不透明 ARGB int；失败返回 fallback。 */
	public static int parseColor(@Nullable String value, int fallback) {
		final Integer parsed = parseColorNullable(value);
		return parsed == null ? fallback : parsed;
	}

	/** 同上，但失败返回 null（用于可为空的背景色）。 */
	@Nullable
	public static Integer parseColor(@Nullable String value, @Nullable Integer fallback) {
		final Integer parsed = parseColorNullable(value);
		return parsed == null ? fallback : parsed;
	}

	@Nullable
	private static Integer parseColorNullable(@Nullable String value) {
		if (value == null || value.isEmpty()) {
			return null;
		}
		try {
			String hex = value.startsWith("#") ? value.substring(1) : value;
			if (hex.length() == 6) {
				return 0xFF000000 | (int) Long.parseLong(hex, 16);
			} else if (hex.length() == 8) {
				return (int) Long.parseLong(hex, 16);
			}
		} catch (NumberFormatException ignored) {
		}
		return null;
	}

	/** ARGB int -> 网页端颜色字符串（不透明时用 #RRGGBB，半透明时用 #AARRGGBB）。 */
	public static String toHex(int argb) {
		final int alpha = (argb >>> 24) & 0xFF;
		return alpha == 0xFF
				? String.format(Locale.ROOT, "#%06X", argb & 0xFFFFFF)
				: String.format(Locale.ROOT, "#%08X", argb);
	}

	/** 旧存档（缺 paddingBase）的基准推断：四边最大值；全为 0 时回退兜底常量。 */
	private static float inferPaddingBase(CRTSignElement element) {
		final float max = Math.max(Math.max(element.paddingTop, element.paddingBottom), Math.max(element.paddingLeft, element.paddingRight));
		return max > 0.0F ? Math.min(max, CRTSignPaddingConfig.MAX_PADDING) : CRTSignPaddingConfig.DEFAULT_TEXT_PADDING;
	}

	private static float round4(float value) {
		return Math.round(value * 10000.0F) / 10000.0F;
	}

	private static float clamp(float value, float min, float max) {
		return Math.max(min, Math.min(max, value));
	}

	static String getString(JsonObject json, String key, String fallback) {
		try {
			return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsString() : fallback;
		} catch (Exception ignored) {
			return fallback;
		}
	}

	static int getInt(JsonObject json, String key, int fallback) {
		try {
			return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsInt() : fallback;
		} catch (Exception ignored) {
			return fallback;
		}
	}

	static float getFloat(JsonObject json, String key, float fallback) {
		try {
			return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsFloat() : fallback;
		} catch (Exception ignored) {
			return fallback;
		}
	}

	static boolean getBoolean(JsonObject json, String key, boolean fallback) {
		try {
			return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsBoolean() : fallback;
		} catch (Exception ignored) {
			return fallback;
		}
	}
}
