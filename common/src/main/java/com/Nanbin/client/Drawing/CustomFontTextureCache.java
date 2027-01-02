package com.Nanbin.client.Drawing;

import com.Nanbin.Registry.RegBlock.BlockCRTExitSign;
import com.Nanbin.client.RouteMap.RouteMapGenerator.StationNameLayout;
import com.Nanbin.client.JavaScriptSupport.JSSignTextureBaker;
import mtr.client.Config;
import mtr.client.CustomResources;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import javax.annotation.Nullable;
import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.Nanbin.Init.LOGGER;

public class CustomFontTextureCache {
	/** 出口牌箭头贴图缓存（按方向；值为 null 表示加载失败，渲染器回退矢量箭头）。 */
	private final Map<BlockCRTExitSign.Arrow, BufferedImage> exitArrowImages = new java.util.EnumMap<>(BlockCRTExitSign.Arrow.class);
	private final java.util.Set<BlockCRTExitSign.Arrow> exitArrowLoadAttempted = java.util.EnumSet.noneOf(BlockCRTExitSign.Arrow.class);
	public static final CustomFontTextureCache instance = new CustomFontTextureCache();

	public enum FontType {
		/** 中文常规：思源黑体 HW SC Regular（替换原阿里巴巴普惠体）。 */
		SOURCE_HAN_REGULAR("Source Han Sans HW SC Regular", "font/sourcehansanshwsc_regular.otf"),
		/** 中文粗体：思源黑体 SC Bold（保留原粗体）。 */
		SOURCE_HAN_BOLD("Source Han Sans SC Bold", "font/sourcehansanssc_bold.otf"),
		/** 英文/数字常规：Source Sans 3 Regular（全项目统一使用）。 */
		SOURCE_SANS_REGULAR("Source Sans 3 Regular", "font/sourcesans3_regular.ttf"),
		/** 英文/数字加粗：Source Sans 3 SemiBold（全项目统一使用）。 */
		SOURCE_SANS_SEMIBOLD("Source Sans 3 SemiBold", "font/sourcesans3_semibold.ttf");

		public final String displayName;
		/** 资源包内路径（{@code assets/nanbin/<resourcePath>}）；资源包可放同名文件覆盖。 */
		// 这里允许玩家修改字体，防止因为商用 微软雅黑 等字体侵权
		public final String resourcePath;
		/** mod 自带 classpath 路径（资源包没有覆盖时回退到这里）。 */
		public final String path;

		FontType(String displayName, String resourcePath) {
			this.displayName = displayName;
			this.resourcePath = resourcePath;
			this.path = "/assets/nanbin/" + resourcePath;
		}

		public Identifier resourceId() {
			return new Identifier("nanbin", resourcePath);
		}

		/** 该字体是否属于「加粗」字重。 */
		public boolean isBoldWeight() {
			return this == SOURCE_HAN_BOLD || this == SOURCE_SANS_SEMIBOLD;
		}

		/** 是否是中文字体（含 CJK 字形，可回退画拉丁）。 */
		public boolean isCjkFont() {
			return this == SOURCE_HAN_REGULAR || this == SOURCE_HAN_BOLD;
		}

		/**
		 * 按文本内容选字体：含 CJK → 中文字体（按 {@code bold} 选常规/粗体）；
		 * 纯英文/数字 → Source Sans 3（按 {@code bold} 选 Regular/SemiBold）。
		 */
		public static FontType forText(@Nullable String text, boolean bold) {
			if (text != null && !text.isEmpty() && FontRenderUtils.containsCjk(text)) {
				return bold ? SOURCE_HAN_BOLD : SOURCE_HAN_REGULAR;
			}
			return bold ? SOURCE_SANS_SEMIBOLD : SOURCE_SANS_REGULAR;
		}

		/**
		 * 在「调用方指定字重」的前提下按内容选字体：CJK 文本保留调用方字体的字重，
		 * 拉丁/数字文本换成 Source Sans 3 的对应字重（全项目英文/数字统一用 Source Sans 3）。
		 */
		public static FontType resolve(@Nullable FontType requested, @Nullable String text) {
			return forText(text, requested != null && requested.isBoldWeight());
		}
	}

	public FontType selectedFont = FontType.SOURCE_HAN_REGULAR;
	public int fontSize = 48;

	private final Map<FontType, Font> rawFonts = new HashMap<>();
	private final String textureIdPrefix = "nanbin_font_" + UUID.randomUUID().toString().replace("-", "") + "_";
	private int textureCounter = 0;

	/** 所有字体/牌面纹理由同一个 LRU 管理，按估算字节数封顶（NativeImage + 显存各占一份）。 */
	private static final int MAX_CACHE_ENTRIES = 512;
	private static final long MAX_CACHE_BYTES = 64L * 1024L * 1024L;
	/** 仍在本帧使用的热贴图不淘汰：避免可见牌面超过字节预算时逐帧重烘（抖动）；空闲超过该时长的才移除。 */
	private static final long CACHE_IDLE_EVICT_MS = 5000L;
	/** 纹理可能仍被当前帧已录制的顶点引用，延迟销毁。 */
	private static final long TEXTURE_DESTROY_DELAY_MS = 3000L;

	private final LinkedHashMap<String, CachedTexture> textureCache = new LinkedHashMap<>(256, 0.75F, true);
	private final Map<Identifier, Long> pendingDestroy = new HashMap<>();
	private long cachedBytes = 0L;
	private long lastTrimCheck = 0L;

	private static final class CachedTexture {
		private final Identifier identifier;
		private final long bytes;
		@Nullable
		private final FittedTextTexture fitted;
		private long lastUsedAt;

		private CachedTexture(Identifier identifier, long bytes, @Nullable FittedTextTexture fitted) {
			this.identifier = identifier;
			this.bytes = bytes;
			this.fitted = fitted;
			this.lastUsedAt = System.currentTimeMillis();
		}
	}

	private static long imageBytes(NativeImage image) {
		return (long) image.getWidth() * (long) image.getHeight() * 4L;
	}

	@Nullable
	private CachedTexture lookup(String cacheKey) {
		processPendingDestroy();
		final CachedTexture entry = textureCache.get(cacheKey);
		final long now = System.currentTimeMillis();
		if (entry != null) {
			entry.lastUsedAt = now;
		}
		maybeTrimCache(now);
		return entry;
	}

	/** 缓存一条新贴图；超出条数或字节预算时按 LRU 淘汰并延迟销毁 GPU 纹理。 */
	private void remember(String cacheKey, Identifier identifier, long bytes, @Nullable FittedTextTexture fitted) {
		final CachedTexture previous = textureCache.put(cacheKey, new CachedTexture(identifier, bytes, fitted));
		if (previous != null) {
			cachedBytes -= previous.bytes;
			queueDestroy(previous.identifier);
		}
		cachedBytes += bytes;
		final long now = System.currentTimeMillis();
		if (textureCache.size() > MAX_CACHE_ENTRIES * 2 || cachedBytes > MAX_CACHE_BYTES * 2L) {
			// 越过硬上限时必须立即回收；软预算只按 1 秒节流扫描，避免一批热贴图反复全表扫描却淘汰不了任何条目。
			lastTrimCheck = now;
			trimCache();
		} else {
			maybeTrimCache(now);
		}
		processPendingDestroy();
	}

	private void maybeTrimCache(long now) {
		if ((textureCache.size() > MAX_CACHE_ENTRIES || cachedBytes > MAX_CACHE_BYTES) && now - lastTrimCheck >= 1000L) {
			lastTrimCheck = now;
			trimCache();
		}
	}

	private void trimCache() {
		final Iterator<Map.Entry<String, CachedTexture>> iterator = textureCache.entrySet().iterator();
		final long now = System.currentTimeMillis();
		final int hardEntries = MAX_CACHE_ENTRIES * 2;
		final long hardBytes = MAX_CACHE_BYTES * 2L;
		final boolean hardLimit = textureCache.size() > hardEntries || cachedBytes > hardBytes;
		// 硬上限只降到硬上限为止，而不是一路清到软预算，避免可见牌面较多时整批淘汰→逐帧重烘。
		final int targetEntries = hardLimit ? hardEntries : MAX_CACHE_ENTRIES;
		final long targetBytes = hardLimit ? hardBytes : MAX_CACHE_BYTES;
		while (iterator.hasNext() && textureCache.size() > 1
				&& (textureCache.size() > targetEntries || cachedBytes > targetBytes)) {
			final CachedTexture eldest = iterator.next().getValue();
			if (!hardLimit && now - eldest.lastUsedAt < CACHE_IDLE_EVICT_MS) {
				continue;
			}
			iterator.remove();
			cachedBytes -= eldest.bytes;
			queueDestroy(eldest.identifier);
		}
	}

	private void queueDestroy(@Nullable Identifier identifier) {
		if (identifier != null) {
			pendingDestroy.put(identifier, System.currentTimeMillis());
		}
	}

	private void processPendingDestroy() {
		if (pendingDestroy.isEmpty()) {
			return;
		}
		final long now = System.currentTimeMillis();
		final Iterator<Map.Entry<Identifier, Long>> iterator = pendingDestroy.entrySet().iterator();
		while (iterator.hasNext()) {
			final Map.Entry<Identifier, Long> entry = iterator.next();
			if (now - entry.getValue() < TEXTURE_DESTROY_DELAY_MS) {
				continue;
			}
			try {
				MinecraftClient.getInstance().getTextureManager().destroyTexture(entry.getKey());
			} catch (Throwable ignored) {
			}
			iterator.remove();
		}
	}

	/**
	 * 释放一张由本类注册、但不归 LRU 管理的纹理（例如 WebImageCache 淘汰网络图片时调用）。
	 * 实际销毁会延后，避免当前帧已录制的顶点采样到已删除的纹理。
	 */
	public void releaseTexture(@Nullable Identifier identifier) {
		queueDestroy(identifier);
		processPendingDestroy();
	}

	// 无MTR兜底，缺失字体返回空占位纹理（你可自行替换默认纯色图）
	private Identifier fallbackEmptyTexCache;

	private CustomFontTextureCache() {
	}

	/**
	 * 兜底空白纹理：**懒创建**。
	 *
	 * <p>类初始化阶段（mod 初始化 / 资源重载监听注册）绝不能碰 GL —— 之前构造函数里直接
	 * {@code registerDynamicTexture} 会在渲染上下文就绪前调用 GL，导致 lwjgl_opengl.dll 崩溃。
	 * 现在第一次真正需要兜底纹理时才创建。</p>
	 */
	private Identifier fallbackTex() {
		if (fallbackEmptyTexCache == null) {
			final NativeImage blankImg = new NativeImage(2, 2, false);
			blankImg.fillRect(0, 0, 2, 2, 0x00000000);
			final NativeImageBackedTexture blankTex = new NativeImageBackedTexture(blankImg);
			fallbackEmptyTexCache = MinecraftClient.getInstance().getTextureManager()
					.registerDynamicTexture("nanbin_empty_fallback", blankTex);
		}
		return fallbackEmptyTexCache;
	}

	// region 对外API
	public Identifier getTextTexture(String text, float maxWidth) {
		return getTextTexture(text, maxWidth, selectedFont);
	}

	public Identifier getTextTexture(String text, float maxWidth, FontType fontType) {
		return getTextTexture(text, maxWidth, fontType, fontSize, Color.WHITE);
	}

	public Identifier getTextTexture(String text, float maxWidth, FontType fontType, int fontSize, Color textColor) {
		final String displayText = extractVisibleText(text);
		if (displayText.isEmpty()) {
			return fallbackTex();
		}

		final int resolution = Config.dynamicTextureResolution();
		final String cacheKey = "res" + resolution + "|" + fontType.name() + "|" + displayText + "|" + maxWidth + "|" + fontSize + "|" + textColor.getRGB();
		final CachedTexture cached = lookup(cacheKey);
		if (cached != null) {
			return cached.identifier;
		}

		final Font rawFont = getRawFont(fontType);
		if (rawFont == null) {
			return fallbackTex();
		}
		final NativeImage nativeImage = TextRenderer.render(displayText, maxWidth, rawFont, fontSize, textColor);
		if (nativeImage == null) {
			return fallbackTex();
		}
		final Identifier id = registerTexture(nativeImage, "");
		remember(cacheKey, id, imageBytes(nativeImage), null);
		return id;
	}

	public static class FittedTextTexture {
		public final Identifier identifier;
		public final int width;
		public final int height;
		// 像素图：JS 指示牌烘焙贴图时直接拿它合成，避免回查纹理
		@Nullable
		public final NativeImage image;

		public FittedTextTexture(Identifier identifier, int width, int height) {
			this(identifier, width, height, null);
		}

		public FittedTextTexture(Identifier identifier, int width, int height, @Nullable NativeImage image) {
			this.identifier = identifier;
			this.width = width;
			this.height = height;
			this.image = image;
		}
	}

	public FittedTextTexture getFittedTextTexture(String text, FontType fontType, int fontSize, Color textColor) {
		return getFittedTextTexture(text, fontType, fontSize, textColor, false);
	}

	public FittedTextTexture getFittedTextTexture(String text, FontType fontType, int fontSize, Color textColor, boolean bold) {
		final String displayText = extractVisibleText(text);
		if (displayText.isEmpty()) {
			return new FittedTextTexture(fallbackTex(), 0, 0);
		}

		final int resolution = Config.dynamicTextureResolution();
		final String cacheKey = "res" + resolution + "|fit|" + fontType.name() + "|" + displayText + "|" + fontSize + "|" + textColor.getRGB() + "|" + bold;
		final CachedTexture cached = lookup(cacheKey);
		if (cached != null && cached.fitted != null) {
			return cached.fitted;
		}

		final Font rawFont = getRawFont(fontType);
		if (rawFont == null) {
			return new FittedTextTexture(fallbackTex(), 0, 0);
		}

		final NativeImage nativeImage = FittedTextRenderer.render(displayText, rawFont, fontSize, textColor, bold);
		if (nativeImage == null) {
			return new FittedTextTexture(fallbackTex(), 0, 0);
		}

		final NativeImageBackedTexture texture = new NativeImageBackedTexture(nativeImage);
		final String name = textureIdPrefix + "f" + (textureCounter++);
		final FittedTextTexture result = new FittedTextTexture(
				MinecraftClient.getInstance().getTextureManager().registerDynamicTexture(name, texture),
				nativeImage.getWidth(),
				nativeImage.getHeight(),
				nativeImage
		);
		remember(cacheKey, result.identifier, imageBytes(nativeImage), result);
		return result;
	}

	public Identifier getSignTexture(String stationName, int stationColor, int routeColor, String routeNumber, String platformNumber, float aspect, FontType fontType) {
		return getSignTexture(stationName, stationColor, routeColor, routeNumber, platformNumber, aspect, fontType, fontSize, fontType,
				StationNameLayout.TOP_BAR_END, StationNameLayout.TEXT_END, 0F, 0F, 0F, StationNameLayout.BOTTOM_BAR_START,
				0.5F, 0.02F, StationNameLayout.TEXT_VERTICAL_ALIGN, StationNameLayout.TEXT_BASE_Y_OFFSET,
				0.04F, 0.12F, 0.20F,
				0F, StationNameLayout.CIRCLE_RADIUS_H, StationNameLayout.CIRCLE_RADIUS_W, StationNameLayout.CIRCLE_STROKE_H,
				StationNameLayout.CIRCLE_FONT_RATIO, false, false, 0F, 0F);
	}

	/**
	 * 全参数版站名牌纹理：布局/字号/圆参数全部由调用方传入（见 {@link SignRenderer}）。
	 * 数据暂缺时回退到空白纹理，不再跳过渲染。
	 *
	 * @param whiteBackground 是否把白底也烘焙进贴图（站名牌渲染器画单四边形时必须为 true）
	 * @param borderXRatio    白边宽度（占贴图宽度的比例），色条/文字/圆都内缩到这里面
	 * @param borderYRatio    白边高度（占贴图高度的比例）
	 */
	public Identifier getSignTexture(String stationName, int stationColor, int routeColor, String routeNumber, String platformNumber, float aspect, FontType fontType, int fontSize, FontType circleFontType, float topBarEnd, float textEnd, float middleBarStart, float middleBarEnd, float middleBarWidth, float bottomBarStart, float latinFontRatio, float gapRatio, float verticalBias, float extraOffsetRatio, float textMarginDefault, float textMarginMedium, float textMarginShort, float circleCenterYOffset, float circleRadiusHRatio, float circleRadiusWRatio, float strokeHRatio, float circleFontRatio, boolean invertedCircle, boolean whiteBackground, float borderXRatio, float borderYRatio) {
		final String displayText = extractVisibleText(stationName);
		if (displayText.isEmpty()) {
			return fallbackTex();
		}

		final int resolution = Config.dynamicTextureResolution();
		final String cacheKey = "res" + resolution + "|sign|" + fontType.name() + "|" + fontSize + "|" + circleFontType.name() + "|" + topBarEnd + "|" + textEnd + "|" + middleBarStart + "|" + middleBarEnd + "|" + middleBarWidth + "|" + bottomBarStart + "|" + latinFontRatio + "|" + gapRatio + "|" + verticalBias + "|" + extraOffsetRatio + "|" + textMarginDefault + "|" + textMarginMedium + "|" + textMarginShort + "|" + circleCenterYOffset + "|" + circleRadiusHRatio + "|" + circleRadiusWRatio + "|" + strokeHRatio + "|" + circleFontRatio + "|" + invertedCircle + "|" + whiteBackground + "|" + borderXRatio + "|" + borderYRatio + "|" + displayText + "|" + stationColor + "|" + routeColor + "|" + routeNumber + "|" + platformNumber + "|" + aspect;
		final CachedTexture cached = lookup(cacheKey);
		if (cached != null) {
			return cached.identifier;
		}

		final Font rawFont = getRawFont(fontType);
		final Font circleRawFont = getRawFont(circleFontType);

		if (rawFont == null) {
			return fallbackTex();
		}
		final Font latinRawFont = getRawFont(fontType != null && fontType.isBoldWeight() ? FontType.SOURCE_SANS_SEMIBOLD : FontType.SOURCE_SANS_REGULAR);
		final NativeImage nativeImage = SignRenderer.render(displayText, stationColor, routeColor, routeNumber, platformNumber, aspect, rawFont, latinRawFont, fontSize, circleRawFont, topBarEnd, textEnd, middleBarStart, middleBarEnd, middleBarWidth, bottomBarStart, latinFontRatio, gapRatio, verticalBias, extraOffsetRatio, textMarginDefault, textMarginMedium, textMarginShort, circleCenterYOffset, circleRadiusHRatio, circleRadiusWRatio, strokeHRatio, circleFontRatio, invertedCircle, whiteBackground, borderXRatio, borderYRatio);
		if (nativeImage == null) {
			return fallbackTex();
		}
		final Identifier id = registerTexture(nativeImage, "s");
		remember(cacheKey, id, imageBytes(nativeImage), null);
		return id;
	}

	private static String extractVisibleText(String text) {
		if (text == null || text.isEmpty()) return "";
		final int idx = text.indexOf("||");
		return idx >= 0 ? text.substring(0, idx) : text;
	}

	/**
	 * 对外暴露已加载的 java.awt.Font（供 CRTSignTextMetrics / CRTSignLayoutPainter 做
	 * 墨区测量与文字烘焙）。字体尚未加载成功时返回 null，调用方需自行回退近似度量。
	 */
	@Nullable
	public Font getJavaFont(@Nullable FontType fontType) {
		return fontType == null ? null : getRawFont(fontType);
	}

	/** 供 UI（编辑器界面）复用的原始 AWT 字体；字体文件缺失时返回 null。 */
	@Nullable
	public Font getRawFontForUi(FontType fontType) {
		return getRawFont(fontType);
	}

	private Font getRawFont(FontType fontType) {
		Font rawFont = rawFonts.get(fontType);
		if (rawFont == null) {
			rawFont = loadFont(fontType);
			if (rawFont != null) rawFonts.put(fontType, rawFont);
		}
		return rawFont;
	}

	/**
	 * 加载字体：**优先资源包**（{@code assets/nanbin/font/...}，可被任意资源包同名覆盖），
	 * 资源包里没有时回退到 mod 自带 classpath。资源重载（F3+T / 应用资源包）后会清空缓存重新加载。
	 *
	 * <p>三段式兜底（任何一段失败都不会让导视牌变成空白）：
	 * <ol>
	 *   <li>资源管理器里的字体（资源包覆盖优先）；</li>
	 *   <li>mod jar 内自带字体（classpath）；</li>
	 *   <li>系统逻辑字体（{@link Font#SANS_SERIF}）——只影响字形观感，不会丢字。</li>
	 * </ol>
	 * 字体解析失败（个别机器上 16MB 的 OTF 可能解析异常）时必须走完这三段，
	 * 否则文字元素全部为空，表现就是「牌子只有底色、没有文字」。</p>
	 */
	private Font loadFont(FontType fontType) {
		final Identifier resourceId = fontType.resourceId();
		try {
			final MinecraftClient client = MinecraftClient.getInstance();
			if (client != null) {
				final var resourceManager = client.getResourceManager();
				if (resourceManager != null) {
					final var resource = resourceManager.getResource(resourceId);
					if (resource.isPresent()) {
						try (InputStream is = resource.get().getInputStream()) {
							final Font font = Font.createFont(Font.TRUETYPE_FONT, is);
							LOGGER.info("Font [{}] loaded from resource pack: {} (family={})", fontType.name(), resourceId, font.getFamily());
							return font;
						}
					}
				}
			}
		} catch (Throwable t) {
			// 资源管理器未就绪 / 资源包字体损坏：继续走自带字体
			LOGGER.warn("Font [{}] from resource pack {} could not be used ({}), falling back to bundled font", fontType.name(), resourceId, t.toString());
		}
		try (InputStream is = getClass().getResourceAsStream(fontType.path)) {
			if (is == null) {
				LOGGER.error("Font file not found: {} ({})", fontType.path, fontType.displayName);
			} else {
				final Font font = Font.createFont(Font.TRUETYPE_FONT, is);
				LOGGER.info("Font [{}] loaded from bundled jar: {} (family={})", fontType.name(), fontType.path, font.getFamily());
				return font;
			}
		} catch (Exception e) {
			LOGGER.error("Failed to load bundled font [{}] from {}", fontType.name(), fontType.path, e);
		}
		// 最后兜底：系统逻辑字体。宁可字形不同，也不能让整块导视牌没有文字。
		final Font fallback = new Font(Font.SANS_SERIF, Font.PLAIN, 12);
		LOGGER.error("Font [{}] is unavailable on this machine - falling back to system font '{}'. "
				+ "Signs still render, but glyphs differ from the bundled fonts.", fontType.name(), fallback.getFamily());
		return fallback;
	}

	/**
	 * 获取一个纯色纹理（1×1 像素，拉伸绘制即实心矩形），按颜色缓存。
	 * 必须在渲染线程调用。
	 */
	public Identifier getSolidColorTexture(int color) {
		final String cacheKey = "solid|" + color;
		final CachedTexture cached = lookup(cacheKey);
		if (cached != null) {
			return cached.identifier;
		}
		final NativeImage nativeImage = new NativeImage(1, 1, false);
		// NativeImage 期望 ABGR（见 FontRenderUtils.toNativeImage），而 color 为 ARGB，需重排字节
		final int abgr = ((color >>> 24) & 0xFF) << 24 | (color & 0xFF) << 16 | ((color >>> 8) & 0xFF) << 8 | ((color >>> 16) & 0xFF);
		nativeImage.setColor(0, 0, abgr);
		final Identifier id = registerTexture(nativeImage, "solid");
		remember(cacheKey, id, 64L, null);
		return id;
	}

	/** 注册一张外部（网络）加载的 NativeImage 为动态纹理，返回其 Identifier。必须在渲染线程调用。 */
	public Identifier registerWebTexture(NativeImage nativeImage) {
		final NativeImageBackedTexture texture = new NativeImageBackedTexture(nativeImage);
		return MinecraftClient.getInstance().getTextureManager().registerDynamicTexture(textureIdPrefix + "web" + (textureCounter++), texture);
	}

	/**
	 * 站台信息屏顶部条带贴图：灰色矩形 + 本站名 + 线路上一站名合成一张纹理，按参数缓存。
	 * 必须在渲染线程调用。
	 */
	public Identifier getStationInfoBandTexture(String stationName, String prevStationName, String nextStationName, int lineColor, boolean flip, FontType fontType, int fontSize, float latinFontRatio, float gapRatio, int textColor, int rectColor, float bandWidth, float bandHeight, float rectLeft, float rectLength, float rectHeight, float rightGap, float margin, int prevFontSize, float prevMaxWidth, float prevMaxHeight) {
		final String displayText = extractVisibleText(stationName);
		final String prevText = extractVisibleText(prevStationName);
		final String nextText = extractVisibleText(nextStationName);
		final int resolution = Config.dynamicTextureResolution();
		final String cacheKey = "res" + resolution + "|sib|" + fontType.name() + "|" + displayText + "|" + prevText + "|" + nextText + "|" + lineColor + "|" + flip + "|" + fontSize + "|" + latinFontRatio + "|" + gapRatio + "|" + textColor + "|" + rectColor + "|" + bandWidth + "|" + bandHeight + "|" + rectLeft + "|" + rectLength + "|" + rectHeight + "|" + rightGap + "|" + margin + "|" + prevFontSize + "|" + prevMaxWidth + "|" + prevMaxHeight;
		final CachedTexture cached = lookup(cacheKey);
		if (cached != null) {
			return cached.identifier;
		}

		final Font rawFont = getRawFont(fontType);
		if (rawFont == null) {
			return fallbackTex();
		}
		final Font latinRawFont = getRawFont(FontType.SOURCE_SANS_REGULAR);
		final NativeImage nativeImage = StationInfoBandRenderer.render(displayText, prevText, nextText, lineColor, flip, bandWidth, bandHeight, rawFont, latinRawFont, fontSize, latinFontRatio, gapRatio, textColor, rectColor, rectLeft, rectLength, rectHeight, rightGap, margin, prevFontSize, prevMaxWidth, prevMaxHeight);
		if (nativeImage == null) {
			return fallbackTex();
		}
		final Identifier id = registerTexture(nativeImage, "sib");
		remember(cacheKey, id, imageBytes(nativeImage), null);
		return id;
	}

	/**
	 * 双语（CJK + 拉丁）适配文本贴图：CJK 单行、拉丁最多两行，整体紧贴内容。
	 * 对应来源工程 {@code getBilingualFittedTexture}，供站名牌等需要「上下两行」的牌面使用。
	 */
	public FittedTextTexture getBilingualFittedTexture(String text, FontType fontType, int fontSize, float latinFontRatio, int maxWidth, Color textColor) {
		return getBilingualFittedTexture(text, fontType, fontSize, latinFontRatio, maxWidth, textColor, 0.04F);
	}

	/** 同上，可指定中/拉两行间距（fontSize 的比例）。 */
	public FittedTextTexture getBilingualFittedTexture(String text, FontType fontType, int fontSize, float latinFontRatio, int maxWidth, Color textColor, float gapRatio) {
		final String displayText = extractVisibleText(text);
		if (displayText.isEmpty()) {
			return new FittedTextTexture(fallbackTex(), 0, 0);
		}

		// 中文行用中文字体、英文行用 Source Sans 3（全项目英文/数字统一）
		final boolean boldWeight = fontType != null && fontType.isBoldWeight();
		final FontType cjkFontType = boldWeight ? FontType.SOURCE_HAN_BOLD : FontType.SOURCE_HAN_REGULAR;
		final FontType latinFontType = boldWeight ? FontType.SOURCE_SANS_SEMIBOLD : FontType.SOURCE_SANS_REGULAR;
		final int resolution = Config.dynamicTextureResolution();
		final String cacheKey = "res" + resolution + "|bil|" + cjkFontType.name() + "|" + latinFontType.name() + "|" + displayText + "|" + fontSize + "|" + latinFontRatio + "|" + maxWidth + "|" + textColor.getRGB() + "|" + gapRatio;
		final CachedTexture cached = lookup(cacheKey);
		if (cached != null && cached.fitted != null) {
			return cached.fitted;
		}

		final Font rawFont = getRawFont(cjkFontType);
		final Font latinRawFont = getRawFont(latinFontType);
		// 字体加载失败或渲染失败时不缓存
		if (rawFont == null) {
			return new FittedTextTexture(fallbackTex(), 0, 0);
		}

		final NativeImage nativeImage = BilingualFittedRenderer.render(displayText, rawFont, latinRawFont == null ? rawFont : latinRawFont, fontSize, latinFontRatio, maxWidth, textColor, gapRatio);
		if (nativeImage == null) {
			return new FittedTextTexture(fallbackTex(), 0, 0);
		}

		final FittedTextTexture result = new FittedTextTexture(registerTexture(nativeImage, "bil"), nativeImage.getWidth(), nativeImage.getHeight(), nativeImage);

		remember(cacheKey, result.identifier, imageBytes(nativeImage), result);
		return result;
	}

	/**
	 * PSD 屏蔽门吊板站名牌贴图（白底 + 线路色带 + 圆徽 + 前后站名），对应来源工程
	 * {@code getPSDStationSignTexture}。必须在渲染线程调用。
	 */
	public Identifier getPSDStationSignTexture(String stationName, String prevStationName, String nextStationName, String routeNumber, String stationNumber,
			int lineColor, int textColor, float groupWidth, float bandHeight,
			FontType fontType, FontType circleFontType, int fontSize, int prevFontSize, int badgeFontSize,
			float latinFontRatio, float gapRatio, boolean reverse) {
		final String displayText = extractVisibleText(stationName);
		if (displayText.isEmpty()) {
			return fallbackTex();
		}

		final int resolution = Config.dynamicTextureResolution();
		final String prevText = extractVisibleText(prevStationName);
		final String nextText = extractVisibleText(nextStationName);
		final String cacheKey = "res" + resolution + "|psd|" + fontType.name() + "|" + circleFontType.name() + "|" + displayText + "|" + prevText + "|" + nextText + "|" + routeNumber + "|" + stationNumber + "|" + lineColor + "|" + textColor + "|" + groupWidth + "|" + bandHeight + "|" + fontSize + "|" + prevFontSize + "|" + badgeFontSize + "|" + latinFontRatio + "|" + gapRatio + "|" + reverse;
		final CachedTexture cached = lookup(cacheKey);
		if (cached != null) {
			return cached.identifier;
		}

		final Font rawFont = getRawFont(fontType);
		final Font circleRawFont = getRawFont(circleFontType);
		if (rawFont == null || circleRawFont == null) {
			return fallbackTex();
		}
		final NativeImage nativeImage = PSDCRTStationSignRenderer.render(displayText, prevText, nextText, routeNumber, stationNumber,
				lineColor, textColor, groupWidth, bandHeight, rawFont, circleRawFont, fontSize, prevFontSize, badgeFontSize, latinFontRatio, gapRatio, reverse);
		if (nativeImage == null) {
			return fallbackTex();
		}
		final Identifier id = registerTexture(nativeImage, "psd");
		remember(cacheKey, id, imageBytes(nativeImage), null);
		return id;
	}

	/**
	 * 吊板线路图贴图：整条线路从首站到末站 + 支线 + 换乘圆徽，对应来源工程
	 * {@code getFasciaLineMapTexture}。必须在渲染线程调用。
	 */
	public Identifier getFasciaLineMapTexture(LineMapData data, float groupBlocks, float bandHeight,
			FontType nameFontType, FontType numberFontType, int nameFontSize, int numberFontSize,
			float latinFontRatio, float gapRatio, int textColor, boolean reverse) {
		if (data == null || data.stations().isEmpty()) {
			return fallbackTex();
		}
		final StringBuilder keyBuilder = new StringBuilder();
		keyBuilder.append("res").append(Config.dynamicTextureResolution())
				.append("|map|").append(nameFontType.name()).append('|').append(numberFontType.name())
				.append('|').append(groupBlocks).append('|').append(bandHeight)
				.append('|').append(nameFontSize).append('|').append(numberFontSize)
				.append('|').append(latinFontRatio).append('|').append(gapRatio).append('|').append(textColor)
				.append('|').append(reverse)
				.append("|loop").append(data.loop())
				.append('|').append(data.lineColor()).append('|').append(data.lineNumber()).append('|').append(data.currentIndex());
		appendLineMapStations(keyBuilder, data.stations());
		for (final LineMapData.Branch branch : data.branches()) {
			keyBuilder.append("|B").append(branch.forkIndex()).append('@').append(branch.lineColor()).append('/').append(branch.lineNumber());
			keyBuilder.append('#');
			appendLineMapStations(keyBuilder, branch.afterStations());
			keyBuilder.append('#');
			appendLineMapStations(keyBuilder, branch.beforeStations());
		}
		final String cacheKey = keyBuilder.toString();

		final CachedTexture cached = lookup(cacheKey);
		if (cached != null) {
			return cached.identifier;
		}

		final Font nameFont = getRawFont(nameFontType);
		final Font numberFont = getRawFont(numberFontType);
		if (nameFont == null || numberFont == null) {
			return fallbackTex();
		}
		final NativeImage nativeImage = FasciaCRTRouteMapRenderer.render(data, groupBlocks, bandHeight, nameFont, nameFontSize, numberFont, numberFontSize, latinFontRatio, gapRatio, textColor, reverse);
		if (nativeImage == null) {
			return fallbackTex();
		}
		final Identifier id = registerTexture(nativeImage, "map");
		remember(cacheKey, id, imageBytes(nativeImage), null);
		return id;
	}

	private static void appendLineMapStations(StringBuilder builder, List<LineMapData.Station> stations) {
		for (final LineMapData.Station station : stations) {
			builder.append('|').append(station.name()).append('~').append(station.number());
			for (final LineMapData.Interchange interchange : station.interchanges()) {
				builder.append('~').append(interchange.color()).append(':').append(interchange.number());
			}
		}
	}

	/**
	 * 屏蔽门编号铭牌贴图（线路色正方形 + 居中白色编号），对应来源工程
	 * {@code getDoorNumberPlateTexture}。必须在渲染线程调用。
	 */
	public Identifier getDoorNumberPlateTexture(int number, int lineColor) {
		final int resolution = Config.dynamicTextureResolution();
		final String cacheKey = "res" + resolution + "|dnp|" + number + "|" + lineColor;
		final CachedTexture cached = lookup(cacheKey);
		if (cached != null) {
			return cached.identifier;
		}

		// 铭牌世界尺寸 0.3 格见方，按 crt-station-name 密度（每格 getTextureHeight()/0.96 px）出图
		final int sidePx = Math.max(8, Math.round(0.3F * FontRenderUtils.getTextureHeight() / 0.96F));

		final Font rawFont = getRawFont(FontType.SOURCE_SANS_SEMIBOLD);
		final Identifier id;
		if (rawFont == null) {
			id = createSolidPlateTexture(lineColor, sidePx);
		} else {
			final NativeImage nativeImage = DoorNumberPlateRenderer.render(number, lineColor, rawFont, sidePx, 0.45F, 0.12F);
			id = nativeImage == null ? createSolidPlateTexture(lineColor, sidePx) : registerTexture(nativeImage, "dnp");
		}

		remember(cacheKey, id, (long) sidePx * (long) sidePx * 4L, null);
		return id;
	}

	/**
	 * 换乘指示牌贴图（贴地 1500×700 mm 横版箭头）：线路色左向箭头 + 「换乘N号线 / Transfer to Line N」
	 * + 右端线路编号圆徽。画布宽高比固定为 {@link TransferSignRenderer#STICKER_ASPECT}，高度取当前
	 * 动态贴图分辨率档位，按内容作为 key 缓存。必须在渲染线程调用。
	 */
	public Identifier getTransferSignTexture(int lineColor, String number, String zhLabel, String enLabel) {
		final int resolution = Config.dynamicTextureResolution();
		final String cacheKey = "res" + resolution + "|transfer4|" + lineColor + "|" + number + "|" + zhLabel + "|" + enLabel;
		final CachedTexture cached = lookup(cacheKey);
		if (cached != null) {
			return cached.identifier;
		}

		final Font zhFont = getRawFont(FontType.SOURCE_HAN_REGULAR);
		final Font enFont = getRawFont(FontType.SOURCE_SANS_REGULAR);
		final Font numberFont = getRawFont(FontType.SOURCE_SANS_REGULAR);
		// 贴纸世界尺寸 2.25×1.05 格，按 crt-station-name 密度对齐：短边 1.05 格对应
		// getTextureHeight() × 1.05/0.96（res 2 约 420px 高）
		final int height = Math.max(64, Math.round(FontRenderUtils.getTextureHeight() * 1.05F / 0.96F));
		final BufferedImage image = TransferSignRenderer.render(height, lineColor, number, zhLabel, enLabel, zhFont, enFont, numberFont);
		if (image == null) {
			return fallbackTex();
		}
		final NativeImage nativeImage = FontRenderUtils.toNativeImage(image);
		final Identifier id = registerTexture(nativeImage, "tfs");
		remember(cacheKey, id, imageBytes(nativeImage), null);
		return id;
	}

	/** 出口牌箭头贴图文件名（assets/nanbin/textures/block/sign/ 下）；反方向版本由渲染端按翻转标识水平镜像得到。 */
	private static String exitArrowTextureName(BlockCRTExitSign.Arrow arrow) {
		return switch (arrow == null ? BlockCRTExitSign.Arrow.LEFT : arrow) {
			case UP -> "arrow_up";
			case UP_LEFT -> "arrow_up_left";
			case LEFT -> "arrow";
			case DOWN -> "arrow_down";
			case DOWN_LEFT -> "arrow_down_left";
			case TURN_BACK -> "arrow_turn_back";
		};
	}

	/**
	 * 加载出口牌箭头贴图（透明底 PNG）：资源包覆盖优先，其次 mod jar 自带；
	 * 失败返回 null（渲染器回退矢量箭头）。加载结果（含失败）按方向缓存到 {@link #clearCache()}。
	 */
	@Nullable
	private BufferedImage getExitArrowImage(BlockCRTExitSign.Arrow arrow) {
		final BlockCRTExitSign.Arrow resolved = arrow == null ? BlockCRTExitSign.Arrow.LEFT : arrow;
		if (exitArrowLoadAttempted.contains(resolved)) {
			return exitArrowImages.get(resolved);
		}
		exitArrowLoadAttempted.add(resolved);
		final String fileName = exitArrowTextureName(resolved);
		final String resourcePath = "textures/block/sign/" + fileName + ".png";
		BufferedImage loaded = null;
		try {
			final MinecraftClient client = MinecraftClient.getInstance();
			if (client != null && client.getResourceManager() != null) {
				final var resource = client.getResourceManager().getResource(new Identifier("nanbin", resourcePath));
				if (resource.isPresent()) {
					try (InputStream is = resource.get().getInputStream()) {
						loaded = ImageIO.read(is);
					}
				}
			}
		} catch (Throwable t) {
			LOGGER.warn("Exit sign arrow texture [{}] from resource pack could not be used ({})", resourcePath, t.toString());
		}
		if (loaded == null) {
			try (InputStream is = getClass().getResourceAsStream("/assets/nanbin/" + resourcePath)) {
				if (is != null) {
					loaded = ImageIO.read(is);
				}
			} catch (Exception e) {
				LOGGER.error("Failed to load exit sign arrow texture [{}] from jar", resourcePath, e);
			}
		}
		if (loaded != null) {
			// 统一转成 TYPE_INT_ARGB 便于绘制与读取 alpha
			final BufferedImage argb = new BufferedImage(loaded.getWidth(), loaded.getHeight(), BufferedImage.TYPE_INT_ARGB);
			final Graphics2D g = argb.createGraphics();
			g.drawImage(loaded, 0, 0, null);
			g.dispose();
			loaded = argb;
		} else {
			LOGGER.warn("Exit sign arrow texture [{}] not found, fallback to vector arrow", resourcePath);
		}
		exitArrowImages.put(resolved, loaded);
		return loaded;
	}

	/**
	 * CRT 出口指示牌贴图：163:573 竖直黄底牌面，按箭头方向 + 翻转标识 + 所选出口
	 * （编号与目的地原文）内容寻址缓存。字体缺失时返回兜底贴图。必须在渲染线程调用。
	 */
	public Identifier getExitSignTexture(BlockCRTExitSign.Arrow arrow, boolean flip, List<ExitSignRenderer.Section> sections) {
		final int resolution = Config.dynamicTextureResolution();
		final StringBuilder keyBuilder = new StringBuilder();
		keyBuilder.append("res").append(resolution).append("|exitsign4|")
				.append(arrow == null ? BlockCRTExitSign.Arrow.LEFT.getId() : arrow.getId())
				.append('|').append(flip);
		if (sections != null) {
			for (final ExitSignRenderer.Section section : sections) {
				keyBuilder.append('|').append(section.code());
				for (final String destination : section.destinations()) {
					keyBuilder.append('\u0001').append(destination == null ? "" : destination);
				}
				keyBuilder.append('\u0002');
			}
		}
		final String cacheKey = keyBuilder.toString();
		final CachedTexture cached = lookup(cacheKey);
		if (cached != null) {
			return cached.identifier;
		}

		final Font zhRegular = getRawFont(FontType.SOURCE_HAN_REGULAR);
		final Font zhBold = getRawFont(FontType.SOURCE_HAN_BOLD);
		final Font sansRegular = getRawFont(FontType.SOURCE_SANS_REGULAR);
		final Font sansBold = getRawFont(FontType.SOURCE_SANS_SEMIBOLD);
		if (zhRegular == null || zhBold == null || sansRegular == null || sansBold == null) {
			return fallbackTex();
		}
		// 像素密度与 crt-station-name 对齐：站名牌板面高 0.96 格占满 getTextureHeight()，
		// 出口牌黑面高 47/16 = 2.9375 格，按相同"贴图像素/世界像素"密度放大高度。
		// 精细度 2（384px）时出口牌约 1176px 高，精细度 7 时约 3134px。
		final int height = Math.round(FontRenderUtils.getTextureHeight() * (47F / 16F) / 0.96F);
		final BufferedImage arrowImage = getExitArrowImage(arrow);
		final BufferedImage image = ExitSignRenderer.render(height, arrow, flip, arrowImage, sections,
				zhRegular, zhBold, sansRegular, sansBold);
		if (image == null) {
			return fallbackTex();
		}
		final NativeImage nativeImage = FontRenderUtils.toNativeImage(image);
		final Identifier id = registerTexture(nativeImage, "exs");
		remember(cacheKey, id, imageBytes(nativeImage), null);
		return id;
	}

	/** 字体缺失时的兜底铭牌：纯线路色正方形。 */
	private Identifier createSolidPlateTexture(int lineColor, int sidePx) {
		final int size = Math.max(1, sidePx);
		final BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
		final Graphics2D g = img.createGraphics();
		g.setColor(new Color(lineColor | 0xFF000000, true));
		g.fillRect(0, 0, size, size);
		g.dispose();
		return registerTexture(FontRenderUtils.toNativeImage(img), "dnp");
	}

	/** 注册一张 NativeImage 为动态纹理（带缓存前缀）。必须在渲染线程调用。 */
	private Identifier registerTexture(NativeImage nativeImage, String prefix) {
		final NativeImageBackedTexture texture = new NativeImageBackedTexture(nativeImage);
		return MinecraftClient.getInstance().getTextureManager().registerDynamicTexture(textureIdPrefix + prefix + (textureCounter++), texture);
	}


	public void clearCache() {
		for (final CachedTexture entry : textureCache.values()) {
			queueDestroy(entry.identifier);
		}
		textureCache.clear();
		cachedBytes = 0L;
		rawFonts.clear();
		exitArrowImages.clear();
		exitArrowLoadAttempted.clear();
	}
}
