package com.Nanbin.client.JavaScriptSupport;

import com.Nanbin.Init;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.NativeImageBackedTexture;
import net.minecraft.util.Identifier;

import org.jetbrains.annotations.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 把一帧 JS 指示牌的所有绘制元素烘焙成一张动态贴图。
 *
 * <p>脚本只负责生产元素，元素按绘制顺序合成进一张 NativeImage，牌面最后只画这一张贴图。
 * 这样元素之间的遮挡只由合成顺序决定，不会因为逐个 scheduleRender 的批次/深度问题丢失。
 */
public final class JSSignTextureBaker {

	// 每世界单位烘焙的像素数：与 CustomFontTextureCache 的文字贴图分辨率对齐（0.5 高 = 88px），
	// 合成时基本 1:1 不会糊。过宽时逐级减半，避免贴图失控。
	private static final float PX_PER_WORLD = 176.0F;
	private static final int MAX_CANVAS_WIDTH = 3072;
	private static final float MIN_PX_PER_WORLD = 32.0F;
	// 定时重烘焙，保证时钟、动画类脚本能刷新。
	private static final long REFRESH_MS = 1000L;
	// 取不到某些元素像素时暂停烘焙的时间，期间上层回退到逐元素渲染。
	private static final long FAILURE_BACKOFF_MS = 5000L;
	private static final int MAX_ENTRIES = 192;
	private static final long TEXTURE_DESTROY_DELAY_MS = 3000L;
	private static final Identifier WHITE_TEXTURE = Identifier.of("mtr", "textures/block/white.png");

	private static final Map<String, Baked> CACHE = new HashMap<>();
	private static final Map<String, Long> FAILURES = new HashMap<>();
	private static final Map<Identifier, NativeImage> IMAGE_CACHE = new HashMap<>();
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

	public static final class Baked {
		public final Identifier identifier;
		public final float width;
		public final float height;
		private final NativeImage image;
		private final NativeImageBackedTexture texture;
		private long contentKey;
		private long bakedAt;

		private Baked(Identifier identifier, NativeImageBackedTexture texture, NativeImage image, float width, float height, long contentKey, long bakedAt) {
			this.identifier = identifier;
			this.texture = texture;
			this.image = image;
			this.width = width;
			this.height = height;
			this.contentKey = contentKey;
			this.bakedAt = bakedAt;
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
		/** 调试用：烘焙出来的像素（只读，不要 close）。 */
		public NativeImage debugImage() {
			return image;
		}

		public boolean isFlatColor(int expectedColor) {
			final int expectedAbgr = argbToAbgr(expectedColor | 0xFF000000);
			final int width = image.getWidth();
			final int height = image.getHeight();
			for (int y = 0; y < height; y++) {
				for (int x = 0; x < width; x++) {
					final int color = image.getColor(x, y);
					if ((color >>> 24) != 0 && color != expectedAbgr) {
						return false;
					}
				}
			}
			return true;
		}
	}

	/** 每世界单位烘焙的像素数（供其它烘焙管线计算贴图分辨率）。 */
	public static float getPixelsPerWorldUnit() {
		return PX_PER_WORLD;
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

		final long maxAge = refreshMs > 0L ? refreshMs : REFRESH_MS;
		final Baked cached = CACHE.get(signKey);
		if (cached != null && cached.contentKey == contentKey && now - cached.bakedAt < maxAge) {
			return cached;
		}

		final Long failedAt = FAILURES.get(signKey);
		if (failedAt != null && now - failedAt < FAILURE_BACKOFF_MS) {
			return null;
		}

		final float density;
		if (pxPerUnit > 0.0F) {
			// 调用方指定分辨率（自由布局：1 设计像素 = 1 贴图像素）
			density = pxPerUnit;
		} else {
			float autoDensity = PX_PER_WORLD;
			while (width * autoDensity > MAX_CANVAS_WIDTH && autoDensity > MIN_PX_PER_WORLD) {
				autoDensity /= 2.0F;
			}
			density = autoDensity;
		}

		final Canvas canvas = new Canvas(Math.max(1, Math.round(width * density)), Math.max(1, Math.round(height * density)), originX, originY, density);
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

		// 尺寸没变时复用同一张纹理，只重新上传像素，避免每秒新建纹理
		if (cached != null && cached.image.getWidth() == canvas.getWidth() && cached.image.getHeight() == canvas.getHeight()) {
			canvas.writeTo(cached.image);
			cached.texture.upload();
			cached.contentKey = contentKey;
			cached.bakedAt = now;
			return cached;
		}

		final NativeImage image = canvas.toNativeImage();
		final NativeImageBackedTexture texture = new NativeImageBackedTexture(image);
		// 牌面贴图是「细笔画文字 + 大色块」的混合体：必须最近邻、不生成/不使用 mipmap。
		// 否则缩小时细笔画会被 mip 平均成底色（世界里表现为"图标在、文字消失"），
		// 而大色块因为面积大仍然可见——正是本次实测的现象。
		texture.setFilter(false, false);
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
		final Baked baked = new Baked(identifier, texture, image, width, height, contentKey, now);
		final Baked previous = CACHE.put(signKey, baked);
		if (previous != null) {
			PENDING_DESTROY.put(previous.identifier, now);
		}
		trimCache(now);
		return baked;
	}

	private static void trimCache(long now) {
		if (CACHE.size() <= MAX_ENTRIES) {
			return;
		}
		final ArrayList<Map.Entry<String, Baked>> entries = new ArrayList<>(CACHE.entrySet());
		entries.sort((a, b) -> Long.compare(a.getValue().bakedAt, b.getValue().bakedAt));
		final int removeCount = entries.size() - MAX_ENTRIES;
		for (int i = 0; i < removeCount; i++) {
			final Baked removed = CACHE.remove(entries.get(i).getKey());
			if (removed != null) {
				PENDING_DESTROY.put(removed.identifier, now);
			}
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

	/** 取贴图像素：按资源路径读 PNG 并缓存。 */
	@Nullable
	private static NativeImage getImage(Identifier textureId) {
		if (IMAGE_CACHE.containsKey(textureId)) {
			return IMAGE_CACHE.get(textureId);
		}
		if (MISSING_IMAGES.contains(textureId)) {
			return null;
		}
		final NativeImage loaded = loadImage(textureId);
		if (loaded == null) {
			MISSING_IMAGES.add(textureId);
		} else {
			IMAGE_CACHE.put(textureId, loaded);
		}
		return loaded;
	}

	@Nullable
	private static NativeImage loadImage(Identifier textureId) {
		// 1) 资源包里的静态贴图（图标、标志底图等）
		try {
			String path = textureId.getPath();
			if (!path.endsWith(".png")) {
				path = path + ".png";
			}
			final Identifier resourceId = Identifier.of(textureId.getNamespace(), path);
			try (java.io.InputStream stream = MinecraftClient.getInstance().getResourceManager().open(resourceId)) {
				return NativeImage.read(stream);
			}
		} catch (Exception ignored) {
			// 不是资源包贴图：继续尝试运行期动态贴图
		}

		// 2) 运行期动态贴图（关键：字体图集 nanbin_font_* / MTR 动态站名贴图）
		//
		// 这些贴图由 CustomFontTextureCache 在「生成文字」时注册进 TextureManager，
		// 资源包里根本没有对应的 png。以前这里只查资源包，于是画布烘焙时
		// FontNotFoundException：文字整段消失（世界看不到字，预览却有内容），
		// 同时每次绘制都刷一条 "Failed to load JS sign texture"。
		final NativeImage dynamic = loadDynamicImage(textureId);
		if (dynamic != null) {
			return dynamic;
		}

		// 3) 两边都没有：只警告一次（同一张贴图不重复刷屏），返回 null 由调用方标记不完整
		reportMissingImage(textureId);
		return null;
	}

	/**
	 * 从 {@link net.minecraft.client.texture.TextureManager} 复制一张运行期贴图的像素。
	 *
	 * <p>必须复制：贴图对象本身随时可能被重上传/销毁，而 {@code IMAGE_CACHE} 会长期持有；
	 * 直接复用同一个 {@link NativeImage} 会在重上传后读到脏数据，甚至在使用中被 close。</p>
	 */
	@Nullable
	private static NativeImage loadDynamicImage(Identifier textureId) {
		try {
			final MinecraftClient client = MinecraftClient.getInstance();
			if (client == null) {
				return null;
			}
			// getOrDefault 不会像 getTexture 那样为缺失贴图创建占位符（也就不会刷日志）
			final net.minecraft.client.texture.AbstractTexture texture =
					client.getTextureManager().getOrDefault(textureId, null);
			if (!(texture instanceof net.minecraft.client.texture.NativeImageBackedTexture backed)) {
				return null;
			}
			final NativeImage source = backed.getImage();
			if (source == null || source.getWidth() <= 0 || source.getHeight() <= 0) {
				return null;
			}
			final NativeImage copy = new NativeImage(source.getWidth(), source.getHeight(), false);
			copy.copyFrom(source);
			return copy;
		} catch (Throwable ignored) {
			// 贴图 API 在该版本不可用/贴图已销毁：按缺失处理，走告警分支
			return null;
		}
	}

	/** 已经报告过「资源包与动态贴图都找不到」的贴图（同 id 只警告一次）。 */
	private static final java.util.Set<Identifier> REPORTED_MISSING_IMAGES = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

	private static void reportMissingImage(Identifier textureId) {
		if (REPORTED_MISSING_IMAGES.add(textureId)) {
			Init.LOGGER.warn("Sign texture not found in resource packs nor in the texture manager: {}. "
					+ "This message is logged once per texture; elements using it will be skipped.", textureId);
		}
	}

	/** 资源重载后清空，避免继续用已失效的像素缓存。 */
	public static void clearCaches() {
		imageVersion++;
		for (final Baked baked : CACHE.values()) {
			PENDING_DESTROY.put(baked.identifier, System.currentTimeMillis());
		}
		CACHE.clear();
		FAILURES.clear();
		IMAGE_CACHE.clear();
		MISSING_IMAGES.clear();
		REPORTED_MISSING_IMAGES.clear();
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
