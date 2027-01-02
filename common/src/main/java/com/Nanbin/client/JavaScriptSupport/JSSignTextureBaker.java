package com.Nanbin.client.JavaScriptSupport;

import com.Nanbin.Init;
import com.Nanbin.client.Drawing.FontRenderUtils;
import mtr.client.Config;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 把一帧 JS 指示牌的所有绘制元素烘焙成一张动态贴图。
 *
 * <p>脚本只负责生产元素，元素按绘制顺序合成进一张 NativeImage，牌面最后只画这一张贴图。
 * 这样元素之间的遮挡只由合成顺序决定，不会因为逐个 scheduleRender 的批次/深度问题丢失。
 */
public final class JSSignTextureBaker {

	// 每世界单位烘焙的像素数（基准值，对应 MTR 动态纹理精细度 3 = 512px 高）：
	// 与 CustomFontTextureCache 的文字贴图分辨率对齐（0.5 高 = 88px），
	// 实际输出再乘 {@link FontRenderUtils#getResolutionScale()} 跟随 MTR「动态纹理精细度」选项。
	// 过宽时逐级减半，避免贴图失控。
	private static final float PX_PER_WORLD = 176.0F;
	private static final int MAX_CANVAS_WIDTH = 3072;
	private static final float MIN_PX_PER_WORLD = 32.0F;
	// 定时重烘焙，保证时钟、动画类脚本能刷新。
	private static final long REFRESH_MS = 1000L;
	/** 传给 {@link #bake} 的特殊刷新间隔：按内容是否变化自适应退避（静态脚本从 1s 逐步退到 10s）。 */
	public static final long ADAPTIVE_REFRESH_MS = -1L;
	private static final long ADAPTIVE_INITIAL_MS = 1000L;
	private static final long ADAPTIVE_MAX_MS = 10_000L;
	// 取不到某些元素像素时暂停烘焙的时间，期间上层回退到逐元素渲染。
	private static final long FAILURE_BACKOFF_MS = 5000L;
	/** 烘焙缓存同时限制条数与估算字节（NativeImage + GPU 纹理各一份）。 */
	private static final int MAX_ENTRIES = 192;
	private static final long MAX_CACHE_BYTES = 96L * 1024L * 1024L;
	/** 仍在本帧使用的热贴图不淘汰：避免可见牌面超过字节预算时逐帧重烘（抖动）；空闲超过该时长的才移除。 */
	private static final long CACHE_IDLE_EVICT_MS = 5000L;
	/** 单张画布的像素上限：约 16 MiB 的 int[]/NativeImage，避免单块牌一次烘焙就吃掉上百 MB。 */
	private static final long MAX_CANVAS_PIXELS = 4L * 1024L * 1024L;
	private static final int DEFAULT_MAX_TEXTURE_SIZE = 4096;
	private static final long TEXTURE_DESTROY_DELAY_MS = 3000L;
	private static final Identifier WHITE_TEXTURE = new Identifier("mtr", "textures/block/white.png");

	private static final Map<String, Baked> CACHE = new HashMap<>();
	private static long cachedBytes = 0L;
	private static long lastTrimCheck = 0L;
	private static final Map<String, Long> FAILURES = new HashMap<>();
	/** 从资源包读取的原始图标像素：LRU + 字节预算，淘汰时关闭 NativeImage。 */
	private static final LinkedHashMap<Identifier, NativeImage> IMAGE_CACHE = new LinkedHashMap<>(64, 0.75F, true);
	private static final int MAX_IMAGE_CACHE_ENTRIES = 128;
	private static final long MAX_IMAGE_CACHE_BYTES = 16L * 1024L * 1024L;
	private static long imageCacheBytes = 0L;
	/** 贴图缓存代际：资源重载 +1，用于让外部派生的重着色缓存失效。 */
	private static int imageVersion = 0;
	private static final Set<Identifier> MISSING_IMAGES = new HashSet<>();
	private static final Map<Identifier, Long> PENDING_DESTROY = new HashMap<>();
	private static int textureCounter = 0;

	private JSSignTextureBaker() {
	}

	/** ARGB -> ABGR 字节重排（NativeImage 的像素接口用 ABGR）。 */
	private static int argbToAbgr(int argb) {
		return (argb & 0xFF00FF00) | ((argb & 0xFF) << 16) | ((argb >>> 16) & 0xFF);
	}

	/** GPU 允许的最大贴图边长缓存（-1 = 尚未查询）。 */
	private static int maxTextureSizeCache = -1;

	/**
	 * GPU 允许的最大贴图边长（{@code GL_MAX_TEXTURE_SIZE}），懒查询后缓存。
	 *
	 * <p><b>为什么需要这个：</b>烘焙出来的整牌贴图尺寸远大于普通方块贴图（11 格牌面按 1:1
	 * 是 2816×256）。一旦超过 {@code GL_MAX_TEXTURE_SIZE}，{@code glTexImage2D} 会失败而
	 * 不抛异常——纹理变成"不完整"，采样直接退化为一个恒定颜色，世界里看到的就是
	 * **「整块牌面一片纯色」**。老核显常见上限只有 2048，正好会踩到。</p>
	 *
	 * @return 上限像素数；GL 不可用（非渲染线程）时返回 0，表示未知
	 */
	public static int getMaxTextureSize() {
		if (maxTextureSizeCache > 0) {
			return maxTextureSizeCache;
		}
		try {
			final int size = org.lwjgl.opengl.GL11.glGetInteger(org.lwjgl.opengl.GL11.GL_MAX_TEXTURE_SIZE);
			if (size > 0) {
				maxTextureSizeCache = size;
				Init.LOGGER.info("GPU max texture size = {} px (sign plate bake is clamped to this)", size);
				return size;
			}
		} catch (Throwable t) {
			// 不在渲染线程或 GL 未就绪：返回 0，调用方按原有固定上限处理
		}
		return 0;
	}

	/**
	 * 一份实际持有的字节/显存贴图。相同像素内容的多个牌面（同一布局的不同元素 id、
	 * 重复摆放的牌、同一时钟等多个 JS 实例）共用同一份 SharedTexture，按引用计数释放，
	 * 避免“内容一模一样却各生成一遍”。
	 */
	private static final class SharedTexture {
		private final Identifier identifier;
		private final NativeImageBackedTexture texture;
		private final NativeImage image;
		private final long bytes;
		private long pixelHash;
		private int refs;

		private SharedTexture(Identifier identifier, NativeImageBackedTexture texture, NativeImage image, long pixelHash) {
			this.identifier = identifier;
			this.texture = texture;
			this.image = image;
			this.pixelHash = pixelHash;
			this.bytes = (long) image.getWidth() * (long) image.getHeight() * 4L * 2L;
		}
	}

	public static final class Baked {
		public final Identifier identifier;
		public final float width;
		public final float height;
		private final SharedTexture shared;
		private long contentKey;
		private long bakedAt;
		private long lastUsedAt;
		/** 自适应刷新模式下，距离下次检查脚本内容的间隔。 */
		private long checkIntervalMs;
		/** 纯色检测结果缓存：牌面每帧都会查询，不能每帧全图像素扫描。 */
		private boolean flatComputed;
		private boolean flatResult;
		private int flatExpectedAbgr;

		private Baked(SharedTexture shared, float width, float height, long contentKey, long bakedAt, long checkIntervalMs) {
			this.identifier = shared.identifier;
			this.shared = shared;
			this.width = width;
			this.height = height;
			this.contentKey = contentKey;
			this.bakedAt = bakedAt;
			this.lastUsedAt = bakedAt;
			this.checkIntervalMs = checkIntervalMs;
		}

		/**
		 * 烘焙结果是否「只有底色、没有任何内容」。
		 *
		 * <p>牌面背景是整块填色绘制的，所以一块「元素全部丢失 / 文字全部为空」的牌子
		 * 烘焙出来就是一张纯色图——这正是「只显示黑框白底、文字和图标都没有」的成因。
		 * 这里做一次纯色判定，好让上层能明确地报出来，而不是让用户对着一块空牌面猜。</p>
		 *
		 * @param expectedColor 预期的底色（ARGB）；贴图里出现任何不同于底色的不透明像素即视为「有内容」
		 */
		public boolean isFlatColor(int expectedColor) {
			final int expectedAbgr = argbToAbgr(expectedColor | 0xFF000000);
			if (flatComputed && flatExpectedAbgr == expectedAbgr) {
				return flatResult;
			}
			final NativeImage image = shared.image;
			final int width = image.getWidth();
			final int height = image.getHeight();
			boolean flat = true;
			for (int y = 0; y < height; y++) {
				for (int x = 0; x < width; x++) {
					final int color = image.getColor(x, y);
					if ((color >>> 24) != 0 && color != expectedAbgr) {
						flat = false;
						break;
					}
				}
				if (!flat) {
					break;
				}
			}
			flatComputed = true;
			flatResult = flat;
			flatExpectedAbgr = expectedAbgr;
			return flat;
		}
	}

	private static Baked wrap(SharedTexture shared, float width, float height, long contentKey, long now, long checkIntervalMs) {
		shared.refs++;
		return new Baked(shared, width, height, contentKey, now, checkIntervalMs);
	}

	/** 释放一个缓存引用；只有最后一个引用消失时才安排延迟销毁纹理并归还字节预算。 */
	private static void release(@Nullable Baked baked, long now) {
		if (baked == null) {
			return;
		}
		final SharedTexture shared = baked.shared;
		shared.refs--;
		if (shared.refs <= 0) {
			cachedBytes -= shared.bytes;
			PENDING_DESTROY.put(shared.identifier, now);
		}
	}

	@Nullable
	private static SharedTexture findSharedByContent(Canvas canvas, long pixelHash) {
		for (final Baked baked : CACHE.values()) {
			final SharedTexture shared = baked.shared;
			if (shared.pixelHash == pixelHash
					&& shared.image.getWidth() == canvas.getWidth()
					&& shared.image.getHeight() == canvas.getHeight()
					&& canvas.samePixels(shared.image)) {
				return shared;
			}
		}
		return null;
	}

	/** 每世界单位烘焙的像素数（已按当前 MTR 动态纹理精细度缩放，供其它烘焙管线计算贴图分辨率）。 */
	public static float getPixelsPerWorldUnit() {
		return PX_PER_WORLD * FontRenderUtils.getResolutionScale();
	}

	/**
	 * 取（必要时重烘焙）某块 JS 牌面的贴图。
	 *
	 * @param signKey    牌面实例标识（同脚本不同牌面各自独立）
	 * @param contentKey 内容指纹（哈希），变化时立即重烘焙
	 * @param originX    牌面内容区左上角在脚本坐标系中的 x
	 * @param originY    牌面内容区左上角在脚本坐标系中的 y
	 * @param width      内容区宽（世界单位）
	 * @param height     内容区高（世界单位）
	 * @param painter    运行脚本的执行体（内部会以收集模式调用各 render 方法）
	 * @return 烘焙结果；无法烘焙时返回 null，调用方应回退到逐元素渲染
	 */
	@Nullable
	public static Baked bake(String signKey, long contentKey, float originX, float originY, float width, float height, Runnable painter) {
		return bake(signKey, contentKey, originX, originY, width, height, 0.0F, painter);
	}

	/**
	 * 同上，但允许调用方指定「每坐标单位烘焙多少像素」。
	 *
	 * <p>CRT 导视牌自由布局的坐标是「设计像素」，希望 1 设计像素 ≈ 1 贴图像素，
	 * 因此传 {@code pxPerUnit = 1}（宽高也直接用设计像素），而不是 0 走世界单位自适应。
	 * 传入 &lt;= 0 时行为与原方法完全一致（按 {@link #PX_PER_WORLD} 自适应）。</p>
	 *
	 * @param pxPerUnit 每坐标单位的烘焙像素数；&lt;= 0 表示按世界单位自动计算
	 */
	@Nullable
	public static Baked bake(String signKey, long contentKey, float originX, float originY, float width, float height, float pxPerUnit, Runnable painter) {
		return bake(signKey, contentKey, originX, originY, width, height, pxPerUnit, 0L, painter);
	}

	/**
	 * 完整版：额外指定重烘焙间隔。
	 *
	 * <p>JS 脚本牌面有动画/时钟，需要每秒重烘；而 CRT 自由布局是静态内容，
	 * 内容指纹不变时没必要每秒重烘（内容一变仍会立即重烘）。调用方按需传更大的间隔。</p>
	 *
	 * @param refreshMs 内容不变时的最长复用时间（毫秒）；&lt;= 0 表示默认 {@link #REFRESH_MS}
	 */
	@Nullable
	public static Baked bake(String signKey, long contentKey, float originX, float originY, float width, float height, float pxPerUnit, long refreshMs, Runnable painter) {
		if (width <= 0.0F || height <= 0.0F) {
			return null;
		}

		final long now = System.currentTimeMillis();
		processPendingDestroy(now);
		// 动态纹理精细度参与内容指纹：MTR 设置一改就重烘；调用方传入的 contentKey 仍只表达牌面内容
		contentKey = contentKey * 31L + Config.dynamicTextureResolution();

		final boolean adaptive = refreshMs == ADAPTIVE_REFRESH_MS;
		final long fixedMaxAge = refreshMs > 0L ? refreshMs : REFRESH_MS;
		// 只有静态/低频重烘的牌面才做跨牌面共享：每秒变化的时钟等动态牌面若共享贴图，
		// 每次内容变化都要为其中一块分配新纹理，反而增加分配/销毁抖动。
		final boolean allowSharing = adaptive || fixedMaxAge > REFRESH_MS;
		final Baked cached = CACHE.get(signKey);
		if (cached != null && cached.contentKey == contentKey) {
			final long limit = adaptive ? Math.max(ADAPTIVE_INITIAL_MS, cached.checkIntervalMs) : fixedMaxAge;
			if (now - cached.bakedAt < limit) {
				cached.lastUsedAt = now;
				maybeTrim(now, signKey);
				return cached;
			}
		}

		final Long failedAt = FAILURES.get(signKey);
		if (failedAt != null && now - failedAt < FAILURE_BACKOFF_MS) {
			return null;
		}

		float density;
		final float resolutionScale = FontRenderUtils.getResolutionScale();
		if (pxPerUnit > 0.0F) {
			// 调用方指定基准分辨率（自由布局画布密度由 CRTSignLayoutPainter.bakeDensity 算出，已含精细度缩放）
			density = pxPerUnit;
		} else {
			// 未显式指定时按世界单位自动计算：基准密度 × MTR 动态纹理精细度倍率，超宽时逐级减半
			float autoDensity = PX_PER_WORLD * resolutionScale;
			final float minDensity = MIN_PX_PER_WORLD * resolutionScale;
			while (width * autoDensity > MAX_CANVAS_WIDTH && autoDensity > minDensity) {
				autoDensity /= 2.0F;
			}
			density = autoDensity;
		}

		// 硬上限：任何调用方给的 pxPerUnit / 宽高都不能让单张画布超过 GPU 贴图边长或像素预算
		int pixelWidth = Math.max(1, Math.round(width * density));
		int pixelHeight = Math.max(1, Math.round(height * density));
		final int maxDimension = Math.max(256, getMaxTextureSize() > 0 ? getMaxTextureSize() : DEFAULT_MAX_TEXTURE_SIZE);
		float shrink = 1.0F;
		if (pixelWidth > maxDimension) {
			shrink = Math.min(shrink, maxDimension / (float) pixelWidth);
		}
		if (pixelHeight > maxDimension) {
			shrink = Math.min(shrink, maxDimension / (float) pixelHeight);
		}
		final long pixels = (long) pixelWidth * (long) pixelHeight;
		if (pixels > MAX_CANVAS_PIXELS) {
			shrink = Math.min(shrink, (float) Math.sqrt((double) MAX_CANVAS_PIXELS / (double) pixels));
		}
		if (shrink < 1.0F) {
			density *= shrink;
			pixelWidth = Math.max(1, Math.min(maxDimension, Math.round(width * density)));
			pixelHeight = Math.max(1, Math.min(maxDimension, Math.round(height * density)));
		}
		final Canvas canvas = new Canvas(pixelWidth, pixelHeight, originX, originY, density);
		final CanvasSink sink = new CanvasSink(canvas);
		JSDrawSink.begin(sink);
		try {
			painter.run();
		} catch (Throwable e) {
			Init.LOGGER.error("Failed to bake JS sign texture for {}", signKey, e);
		} finally {
			JSDrawSink.end();
		}

		if (!sink.complete) {
			// 有元素取不到像素（例如资源包里没有这个贴图）：继续用上一张烘焙结果，或让上层回退
			if (FAILURES.size() >= 256) {
				FAILURES.clear();
			}
			FAILURES.put(signKey, now);
			Init.LOGGER.warn("Sign texture bake incomplete for {} (some element textures are missing); reusing previous result", signKey);
			return cached;
		}
		FAILURES.remove(signKey);

		// 空画布诊断：整块牌子画出来什么都没有时，日志里必须能看出来（否则用户只看到「牌子是空的」）
		if (canvas.isEmpty()) {
			Init.LOGGER.warn("Sign texture bake produced an EMPTY canvas for {} ({}x{} px) - "
					+ "check that the CRT fonts loaded (see 'Font [...]' lines above) and that the layout JSON is valid", signKey, canvas.getWidth(), canvas.getHeight());
		}

		// 像素内容去重：同一内容（重复摆放的牌、只换了元素 id 的复制牌、显示同一时间的多个时钟）
		// 只保留一份 NativeImage + GPU 纹理，其余牌面共享引用。
		final long pixelHash = canvas.pixelHash();
		final SharedTexture matched = allowSharing ? findSharedByContent(canvas, pixelHash) : null;
		if (matched != null) {
			if (cached != null && cached.shared == matched) {
				// 内容没变：自适应模式逐步拉长检查间隔，并且不重新上传纹理/不重算纯色。
				cached.contentKey = contentKey;
				cached.bakedAt = now;
				cached.lastUsedAt = now;
				if (adaptive) {
					cached.checkIntervalMs = cached.checkIntervalMs > 0L
							? Math.min(cached.checkIntervalMs * 2L, ADAPTIVE_MAX_MS)
							: ADAPTIVE_INITIAL_MS;
				}
				maybeTrim(now, signKey);
				return cached;
			}
			final Baked replacement = wrap(matched, width, height, contentKey, now, ADAPTIVE_INITIAL_MS);
			final Baked previous = CACHE.put(signKey, replacement);
			if (previous != null) {
				release(previous, now);
			}
			trimCache(now, signKey);
			return replacement;
		}

		// 尺寸没变且该贴图只被自己引用时复用同一张纹理，只重新上传像素
		if (cached != null && cached.shared.refs == 1
				&& cached.shared.image.getWidth() == canvas.getWidth()
				&& cached.shared.image.getHeight() == canvas.getHeight()) {
			canvas.writeTo(cached.shared.image);
			cached.shared.texture.upload();
			cached.shared.pixelHash = pixelHash;
			cached.contentKey = contentKey;
			cached.bakedAt = now;
			cached.lastUsedAt = now;
			cached.flatComputed = false;
			if (adaptive) {
				cached.checkIntervalMs = ADAPTIVE_INITIAL_MS;
			}
			return cached;
		}

		final NativeImage image = canvas.toNativeImage();
		final NativeImageBackedTexture texture = new NativeImageBackedTexture(image);
		final Identifier identifier = MinecraftClient.getInstance().getTextureManager().registerDynamicTexture("nanbin_js_bake_" + (textureCounter++), texture);
		// 上传后检查 GL 错误。超过 GL_MAX_TEXTURE_SIZE 的贴图会静默失败，
		// 纹理不完整 → 采样退化为恒定颜色 → 世界里「整块牌面一片纯色」。
		// 这里必须留下证据，否则这个现象在日志里完全不可见。
		try {
			final int glError = org.lwjgl.opengl.GL11.glGetError();
			if (glError != org.lwjgl.opengl.GL11.GL_NO_ERROR) {
				Init.LOGGER.error("GL error 0x{} after uploading sign texture {}x{} (GPU max texture size = {}). "
						+ "The plate will sample as a single solid colour. Sign key: {}",
						Integer.toHexString(glError), image.getWidth(), image.getHeight(), getMaxTextureSize(), signKey);
			}
		} catch (Throwable ignored) {
			// 非渲染线程：跳过
		}
		final SharedTexture shared = new SharedTexture(identifier, texture, image, pixelHash);
		cachedBytes += shared.bytes;
		final Baked baked = wrap(shared, width, height, contentKey, now, ADAPTIVE_INITIAL_MS);
		final Baked previous = CACHE.put(signKey, baked);
		if (previous != null) {
			release(previous, now);
		}
		trimCache(now, signKey);
		return baked;
	}

	private static void trimCache(long now, String keepKey) {
		if (CACHE.size() <= MAX_ENTRIES && cachedBytes <= MAX_CACHE_BYTES) {
			return;
		}
		final int hardEntries = MAX_ENTRIES * 2;
		final long hardBytes = MAX_CACHE_BYTES * 2L;
		final boolean hardLimit = CACHE.size() > hardEntries || cachedBytes > hardBytes;
		// 硬上限只降到硬上限为止，而不是一路清到软预算，避免可见牌面较多时整批淘汰→逐帧重烘。
		final int targetEntries = hardLimit ? hardEntries : MAX_ENTRIES;
		final long targetBytes = hardLimit ? hardBytes : MAX_CACHE_BYTES;
		final ArrayList<Map.Entry<String, Baked>> entries = new ArrayList<>(CACHE.entrySet());
		entries.sort((a, b) -> Long.compare(a.getValue().lastUsedAt, b.getValue().lastUsedAt));
		for (final Map.Entry<String, Baked> entry : entries) {
			if (CACHE.size() <= 1 || (CACHE.size() <= targetEntries && cachedBytes <= targetBytes)) {
				break;
			}
			if (entry.getKey().equals(keepKey)) {
				continue;
			}
			if (!hardLimit && now - entry.getValue().lastUsedAt < CACHE_IDLE_EVICT_MS) {
				continue;
			}
			final Baked removed = CACHE.remove(entry.getKey());
			if (removed != null) {
				release(removed, now);
			}
		}
	}

	/** 即使没有新贴图产生，也定期清理已离开视野的冷条目，避免内存停在高水位。 */
	private static void maybeTrim(long now, String keepKey) {
		if ((CACHE.size() > MAX_ENTRIES || cachedBytes > MAX_CACHE_BYTES) && now - lastTrimCheck >= 1000L) {
			lastTrimCheck = now;
			trimCache(now, keepKey);
		}
	}

	// 纹理可能还被这一帧的渲染队列引用，延迟销毁。
	private static void processPendingDestroy(long now) {
		if (PENDING_DESTROY.isEmpty()) {
			return;
		}
		PENDING_DESTROY.entrySet().removeIf(entry -> {
			if (now - entry.getValue() < TEXTURE_DESTROY_DELAY_MS) {
				return false;
			}
			try {
				MinecraftClient.getInstance().getTextureManager().destroyTexture(entry.getKey());
			} catch (Exception ignored) {
			}
			return true;
		});
	}

	/** 取贴图像素（已缓存）；给图标重着色等外部派生用途使用。 */
	@Nullable
	public static NativeImage getTextureImage(Identifier textureId) {
		return getImage(textureId);
	}

	/** 贴图缓存代际（资源重载会变化）。 */
	public static int getImageVersion() {
		return imageVersion;
	}

	/**
	 * 该烘焙结果是否仍被全局缓存持有。编辑器等界面不能长期保存 {@link Baked}：
	 * 缓存按字节预算淘汰后会延迟销毁纹理并关闭 NativeImage，旧引用不能再用。
	 */
	public static boolean isCached(@Nullable Baked baked) {
		return baked != null && CACHE.containsValue(baked);
	}

	/** 取贴图像素：按资源路径读 PNG 并缓存。 */
	@Nullable
	private static NativeImage getImage(Identifier textureId) {
		final NativeImage cached = IMAGE_CACHE.get(textureId);
		if (cached != null) {
			return cached;
		}
		if (MISSING_IMAGES.contains(textureId)) {
			return null;
		}
		final NativeImage loaded = loadImage(textureId);
		if (loaded == null) {
			if (MISSING_IMAGES.size() >= 1024) {
				MISSING_IMAGES.clear();
			}
			MISSING_IMAGES.add(textureId);
		} else {
			IMAGE_CACHE.put(textureId, loaded);
			imageCacheBytes += imageBytes(loaded);
			trimImageCache(textureId);
		}
		return loaded;
	}

	private static long imageBytes(NativeImage image) {
		return (long) image.getWidth() * (long) image.getHeight() * 4L;
	}

	private static void closeQuietly(@Nullable NativeImage image) {
		if (image == null) {
			return;
		}
		try {
			image.close();
		} catch (Throwable ignored) {
		}
	}

	/** 资源贴图像素缓存按 LRU 淘汰；被淘汰的图像可能仍被当前一次绘制引用，但像素已拷入画布。 */
	private static void trimImageCache(Identifier keepKey) {
		if (IMAGE_CACHE.size() <= MAX_IMAGE_CACHE_ENTRIES && imageCacheBytes <= MAX_IMAGE_CACHE_BYTES) {
			return;
		}
		final Iterator<Map.Entry<Identifier, NativeImage>> iterator = IMAGE_CACHE.entrySet().iterator();
		while (iterator.hasNext() && (IMAGE_CACHE.size() > MAX_IMAGE_CACHE_ENTRIES || imageCacheBytes > MAX_IMAGE_CACHE_BYTES)) {
			final Map.Entry<Identifier, NativeImage> entry = iterator.next();
			if (IMAGE_CACHE.size() <= 1 || entry.getKey().equals(keepKey)) {
				continue;
			}
			iterator.remove();
			imageCacheBytes -= imageBytes(entry.getValue());
			closeQuietly(entry.getValue());
		}
	}

	@Nullable
	private static NativeImage loadImage(Identifier textureId) {
		try {
			String path = textureId.getPath();
			if (!path.endsWith(".png")) {
				path = path + ".png";
			}
			final Identifier resourceId = new Identifier(textureId.getNamespace(), path);
			// MTR 3.6.3 没有 ResourceManagerHelper.readResource，直接用原版资源管理器读取
			try (java.io.InputStream stream = MinecraftClient.getInstance().getResourceManager().open(resourceId)) {
				return NativeImage.read(stream);
			}
		} catch (Exception e) {
			Init.LOGGER.warn("Failed to load JS sign texture: {}", textureId, e);
			return null;
		}
	}

	/** 资源重载后清空，避免继续用已失效的像素缓存。 */
	public static void clearCaches() {
		imageVersion++;
		final long now = System.currentTimeMillis();
		for (final Baked baked : CACHE.values()) {
			release(baked, now);
		}
		CACHE.clear();
		cachedBytes = 0L;
		FAILURES.clear();
		for (final NativeImage image : IMAGE_CACHE.values()) {
			closeQuietly(image);
		}
		IMAGE_CACHE.clear();
		imageCacheBytes = 0L;
		MISSING_IMAGES.clear();
	}

	private static final class CanvasSink extends JSDrawSink {

		private final Canvas canvas;
		private boolean complete = true;

		private CanvasSink(Canvas canvas) {
			this.canvas = canvas;
		}

		@Override
		public void drawTexture(Identifier textureId, float x, float y, float width, float height, int color) {
			if (width <= 0.0F || height <= 0.0F) {
				return;
			}
			if (WHITE_TEXTURE.equals(textureId)) {
				canvas.fillRect(x, y, width, height, color == -1 ? 0xFFFFFFFF : color);
				return;
			}
			final NativeImage image = getImage(textureId);
			if (image == null) {
				complete = false;
				return;
			}
			canvas.drawImage(image, x, y, width, height, color);
		}

		@Override
		public void drawTextureFlipped(Identifier textureId, float x, float y, float width, float height, int color) {
			if (width <= 0.0F || height <= 0.0F) {
				return;
			}
			if (WHITE_TEXTURE.equals(textureId)) {
				canvas.fillRect(x, y, width, height, color == -1 ? 0xFFFFFFFF : color);
				return;
			}
			final NativeImage image = getImage(textureId);
			if (image == null) {
				complete = false;
				return;
			}
			canvas.drawImageFlipped(image, x, y, width, height, color);
		}

		@Override
		public void drawImage(NativeImage image, float x, float y, float width, float height, int color) {
			if (width > 0.0F && height > 0.0F) {
				canvas.drawImage(image, x, y, width, height, color);
			}
		}

		@Override
		public void drawRotatedQuad(float centerX, float centerY, float width, float height, float radians, int color) {
			if (width <= 0.0F || height <= 0.0F) {
				return;
			}
			canvas.fillRotatedRect(centerX, centerY, width, height, radians, color == -1 ? 0xFFFFFFFF : color);
		}

		@Override
		public void fillRect(float x, float y, float width, float height, int color) {
			if (width <= 0.0F || height <= 0.0F) {
				return;
			}
			canvas.fillRect(x, y, width, height, color == -1 ? 0xFFFFFFFF : color);
		}

		@Override
		public void fillPolygon(float[] xs, float[] ys, int color) {
			if (xs == null || ys == null || xs.length < 3 || xs.length != ys.length) {
				return;
			}
			canvas.fillPolygon(xs, ys, color == -1 ? 0xFFFFFFFF : color);
		}

		@Override
		public void drawTextureRotated(Identifier textureId, float centerX, float centerY, float width, float height, float radians, int color) {
			if (width <= 0.0F || height <= 0.0F) {
				return;
			}
			if (WHITE_TEXTURE.equals(textureId)) {
				canvas.fillRotatedRect(centerX, centerY, width, height, radians, color == -1 ? 0xFFFFFFFF : color);
				return;
			}
			final NativeImage image = getImage(textureId);
			if (image == null) {
				complete = false;
				return;
			}
			canvas.drawImageRotated(image, centerX, centerY, width, height, radians, color);
		}
	}

	/** 直通式 ARGB 画布，内部按 NativeImage 的 ABGR 存储。 */
	private static final class Canvas {

		private final int width;
		private final int height;
		private final float originX;
		private final float originY;
		private final float density;
		private final int[] pixels;

		private Canvas(int width, int height, float originX, float originY, float density) {
			this.width = width;
			this.height = height;
			this.originX = originX;
			this.originY = originY;
			this.density = density;
			this.pixels = new int[width * height];
		}

		private int toPixelX(float worldX) {
			return Math.round((worldX - originX) * density);
		}

		/** 画布是否一个不透明像素都没有（用于诊断「牌子全空」）。 */
		private boolean isEmpty() {
			for (final int pixel : pixels) {
				if (((pixel >>> 24) & 0xFF) != 0) {
					return false;
				}
			}
			return true;
		}

		/** 画布像素指纹：用于跨牌面的内容去重（同尺寸再逐像素确认，避免哈希碰撞）。 */
		private long pixelHash() {
			long hash = 1125899906842597L;
			hash = hash * 31L + width;
			hash = hash * 31L + height;
			for (final int pixel : pixels) {
				hash = (hash ^ pixel) * 1099511628211L;
			}
			return hash;
		}

		private boolean samePixels(NativeImage image) {
			if (image.getWidth() != width || image.getHeight() != height) {
				return false;
			}
			for (int y = 0; y < height; y++) {
				for (int x = 0; x < width; x++) {
					if (image.getColor(x, y) != pixels[y * width + x]) {
						return false;
					}
				}
			}
			return true;
		}

		private int toPixelY(float worldY) {
			return Math.round((worldY - originY) * density);
		}
		private void fillRect(float x, float y, float w, float h, int argb) {
			final int x0 = Math.max(0, toPixelX(x));
			final int y0 = Math.max(0, toPixelY(y));
			final int x1 = Math.min(width, toPixelX(x + w));
			final int y1 = Math.min(height, toPixelY(y + h));
			final int abgr = argbToAbgr(argb);
			for (int py = y0; py < y1; py++) {
				for (int px = x0; px < x1; px++) {
					blendPixel(px, py, abgr);
				}
			}
		}

		private void drawImage(NativeImage image, float x, float y, float w, float h, int tint) {
			final int sourceWidth = image.getWidth();
			final int sourceHeight = image.getHeight();
			if (sourceWidth <= 0 || sourceHeight <= 0) {
				return;
			}
			final int x0 = toPixelX(x);
			final int y0 = toPixelY(y);
			final int x1 = toPixelX(x + w);
			final int y1 = toPixelY(y + h);
			final int destWidth = x1 - x0;
			final int destHeight = y1 - y0;
			if (destWidth <= 0 || destHeight <= 0) {
				return;
			}
			final int tintAbgr = tint == -1 ? -1 : argbToAbgr(tint);
			for (int py = Math.max(0, y0); py < Math.min(height, y1); py++) {
				final int sourceY = (int) ((long) (py - y0) * sourceHeight / destHeight);
				for (int px = Math.max(0, x0); px < Math.min(width, x1); px++) {
					final int sourceX = (int) ((long) (px - x0) * sourceWidth / destWidth);
					final int color = image.getColor(sourceX, sourceY);
					blendPixel(px, py, tintAbgr == -1 ? color : applyTint(color, tintAbgr));
				}
			}
		}

		/** 与 {@link #drawImage} 相同，但按贴图源水平镜像（flipTexture）。 */
		private void drawImageFlipped(NativeImage image, float x, float y, float w, float h, int tint) {
			final int sourceWidth = image.getWidth();
			final int sourceHeight = image.getHeight();
			if (sourceWidth <= 0 || sourceHeight <= 0) {
				return;
			}
			final int x0 = toPixelX(x);
			final int y0 = toPixelY(y);
			final int x1 = toPixelX(x + w);
			final int y1 = toPixelY(y + h);
			final int destWidth = x1 - x0;
			final int destHeight = y1 - y0;
			if (destWidth <= 0 || destHeight <= 0) {
				return;
			}
			final int tintAbgr = tint == -1 ? -1 : argbToAbgr(tint);
			for (int py = Math.max(0, y0); py < Math.min(height, y1); py++) {
				final int sourceY = (int) ((long) (py - y0) * sourceHeight / destHeight);
				for (int px = Math.max(0, x0); px < Math.min(width, x1); px++) {
					final int sourceX = sourceWidth - 1 - (int) ((long) (px - x0) * sourceWidth / destWidth);
					final int color = image.getColor(sourceX, sourceY);
					blendPixel(px, py, tintAbgr == -1 ? color : applyTint(color, tintAbgr));
				}
			}
		}

		private void fillRotatedRect(float centerX, float centerY, float w, float h, float radians, int argb) {
			final float halfW = w * density / 2.0F;
			final float halfH = h * density / 2.0F;
			final float centerPxX = (centerX - originX) * density;
			final float centerPxY = (centerY - originY) * density;
			final float cos = (float) Math.cos(-radians);
			final float sin = (float) Math.sin(-radians);
			final float radius = (float) Math.sqrt(halfW * halfW + halfH * halfH) + 1.0F;
			final int abgr = argbToAbgr(argb);
			final int x0 = Math.max(0, (int) Math.floor(centerPxX - radius));
			final int x1 = Math.min(width, (int) Math.ceil(centerPxX + radius));
			final int y0 = Math.max(0, (int) Math.floor(centerPxY - radius));
			final int y1 = Math.min(height, (int) Math.ceil(centerPxY + radius));
			for (int py = y0; py < y1; py++) {
				final float dy = py + 0.5F - centerPxY;
				for (int px = x0; px < x1; px++) {
					final float dx = px + 0.5F - centerPxX;
					final float localX = dx * cos - dy * sin;
					final float localY = dx * sin + dy * cos;
					if (Math.abs(localX) <= halfW + 0.5F && Math.abs(localY) <= halfH + 0.5F) {
						blendPixel(px, py, abgr);
					}
				}
			}
		}

		/** 实心多边形光栅化：扫描线交点 + 2×2 超采样做边缘抗锯齿（箭头元素用）。 */
		private void fillPolygon(float[] xs, float[] ys, int argb) {
			final int pointCount = xs.length;
			if (pointCount < 3) {
				return;
			}
			// 转换到画布像素坐标
			final float[] pointX = new float[pointCount];
			final float[] pointY = new float[pointCount];
			float minX = Float.MAX_VALUE;
			float minY = Float.MAX_VALUE;
			float maxX = -Float.MAX_VALUE;
			float maxY = -Float.MAX_VALUE;
			for (int i = 0; i < pointCount; i++) {
				pointX[i] = (xs[i] - originX) * density;
				pointY[i] = (ys[i] - originY) * density;
				minX = Math.min(minX, pointX[i]);
				minY = Math.min(minY, pointY[i]);
				maxX = Math.max(maxX, pointX[i]);
				maxY = Math.max(maxY, pointY[i]);
			}
			final int x0 = Math.max(0, (int) Math.floor(minX));
			final int y0 = Math.max(0, (int) Math.floor(minY));
			final int x1 = Math.min(width, (int) Math.ceil(maxX));
			final int y1 = Math.min(height, (int) Math.ceil(maxY));
			final int baseAlpha = (argb >>> 24) & 0xFF;
			final int rgb = argb & 0xFFFFFF;
			final float[] sampleOffset = {0.25F, 0.75F};
			for (int py = y0; py < y1; py++) {
				for (int px = x0; px < x1; px++) {
					int insideCount = 0;
					for (final float offsetY : sampleOffset) {
						for (final float offsetX : sampleOffset) {
							if (insidePolygon(px + offsetX, py + offsetY, pointX, pointY)) {
								insideCount++;
							}
						}
					}
					if (insideCount <= 0) {
						continue;
					}
					final int alpha = baseAlpha * insideCount / 4;
					if (alpha > 0) {
						blendPixel(px, py, (alpha << 24) | rgb);
					}
				}
			}
		}

		/** 奇偶规则点在多边形内判定。 */
		private static boolean insidePolygon(float x, float y, float[] pointX, float[] pointY) {
			boolean inside = false;
			for (int i = 0, j = pointX.length - 1; i < pointX.length; j = i++) {
				final boolean crosses = (pointY[i] > y) != (pointY[j] > y);
				if (crosses) {
					final float intersectX = (pointX[j] - pointX[i]) * (y - pointY[i]) / (pointY[j] - pointY[i]) + pointX[i];
					if (x < intersectX) {
						inside = !inside;
					}
				}
			}
			return inside;
		}

		/** 旋转贴图采样：目标像素中心逆旋转回贴图局部坐标后最近邻取样（图标 rotation 用）。 */
		private void drawImageRotated(NativeImage image, float centerX, float centerY, float w, float h, float radians, int tint) {
			final int sourceWidth = image.getWidth();
			final int sourceHeight = image.getHeight();
			if (sourceWidth <= 0 || sourceHeight <= 0) {
				return;
			}
			final float centerPixelX = (centerX - originX) * density;
			final float centerPixelY = (centerY - originY) * density;
			final float halfWidth = w * density / 2.0F;
			final float halfHeight = h * density / 2.0F;
			if (halfWidth <= 0.0F || halfHeight <= 0.0F) {
				return;
			}
			final float cos = (float) Math.cos(radians);
			final float sin = (float) Math.sin(radians);
			final float radius = (float) Math.sqrt(halfWidth * halfWidth + halfHeight * halfHeight) + 1.0F;
			final int x0 = Math.max(0, (int) Math.floor(centerPixelX - radius));
			final int x1 = Math.min(width, (int) Math.ceil(centerPixelX + radius));
			final int y0 = Math.max(0, (int) Math.floor(centerPixelY - radius));
			final int y1 = Math.min(height, (int) Math.ceil(centerPixelY + radius));
			final int tintAbgr = tint == -1 ? -1 : argbToAbgr(tint);
			for (int py = y0; py < y1; py++) {
				final float dy = py + 0.5F - centerPixelY;
				for (int px = x0; px < x1; px++) {
					final float dx = px + 0.5F - centerPixelX;
					// 逆旋转（正向 = SVG rotate 的顺时针）
					final float localX = dx * cos + dy * sin;
					final float localY = -dx * sin + dy * cos;
					if (Math.abs(localX) > halfWidth || Math.abs(localY) > halfHeight) {
						continue;
					}
					final int sourceX = Math.max(0, Math.min(sourceWidth - 1, (int) ((localX + halfWidth) / (2.0F * halfWidth) * sourceWidth)));
					final int sourceY = Math.max(0, Math.min(sourceHeight - 1, (int) ((localY + halfHeight) / (2.0F * halfHeight) * sourceHeight)));
					final int color = image.getColor(sourceX, sourceY);
					blendPixel(px, py, tintAbgr == -1 ? color : applyTint(color, tintAbgr));
				}
			}
		}

		private void blendPixel(int x, int y, int abgr) {
			final int sourceAlpha = (abgr >>> 24) & 0xFF;
			if (sourceAlpha <= 0) {
				return;
			}
			final int index = y * width + x;
			if (sourceAlpha >= 255) {
				pixels[index] = abgr;
				return;
			}
			final int destination = pixels[index];
			final int destinationAlpha = (destination >>> 24) & 0xFF;
			final float sa = sourceAlpha / 255.0F;
			final float da = destinationAlpha / 255.0F * (1.0F - sa);
			final float outAlpha = sa + da;
			if (outAlpha <= 0.0F) {
				pixels[index] = 0;
				return;
			}
			final int r = Math.min(255, Math.round((((abgr & 0xFF) * sa) + ((destination & 0xFF) * da)) / outAlpha));
			final int g = Math.min(255, Math.round(((((abgr >>> 8) & 0xFF) * sa) + (((destination >>> 8) & 0xFF) * da)) / outAlpha));
			final int b = Math.min(255, Math.round(((((abgr >>> 16) & 0xFF) * sa) + (((destination >>> 16) & 0xFF) * da)) / outAlpha));
			final int a = Math.min(255, Math.round(outAlpha * 255.0F));
			pixels[index] = (a << 24) | (b << 16) | (g << 8) | r;
		}

		private int getWidth() {
			return width;
		}

		private int getHeight() {
			return height;
		}

		// 全量写入：NativeImage(w, h, false) 不保证清零
		private void writeTo(NativeImage image) {
			for (int y = 0; y < height; y++) {
				for (int x = 0; x < width; x++) {
					image.setColor(x, y, pixels[y * width + x]);
				}
			}
		}

		private NativeImage toNativeImage() {
			final NativeImage image = new NativeImage(width, height, false);
			writeTo(image);
			return image;
		}

		// ARGB -> ABGR 字节重排（NativeImage 的像素接口用 ABGR）
		private static int argbToAbgr(int argb) {
			return JSSignTextureBaker.argbToAbgr(argb);
		}

		// 贴图颜色 × 染色（染色为 ABGR）
		private static int applyTint(int abgr, int tintAbgr) {
			final int a = ((abgr >>> 24) & 0xFF) * ((tintAbgr >>> 24) & 0xFF) / 255;
			final int b = ((abgr >>> 16) & 0xFF) * ((tintAbgr >>> 16) & 0xFF) / 255;
			final int g = ((abgr >>> 8) & 0xFF) * ((tintAbgr >>> 8) & 0xFF) / 255;
			final int r = (abgr & 0xFF) * (tintAbgr & 0xFF) / 255;
			return (a << 24) | (b << 16) | (g << 8) | r;
		}
	}
}
