package com.Nanbin.client.Drawing;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.util.Identifier;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static com.Nanbin.Init.LOGGER;

/**
 * 网络图片加载器：在后台线程用 HttpURLConnection 下载图片字节流，
 * 再用 ImageIO.read 解析（原生支持 PNG / JPEG / BMP 三大格式），
 * 最后回到渲染线程注册为动态纹理并缓存，供方块渲染使用。
 *
 * <p>线程、缓存条数与总字节数都有上限：下载走固定大小的守护线程池，
 * 纹理缓存用 LRU 淘汰并通过 {@link CustomFontTextureCache#releaseTexture(Identifier)} 延迟销毁 GPU 纹理。</p>
 */
public class WebImageCache {

	public static final WebImageCache instance = new WebImageCache();

	/** 连接 / 读取超时（毫秒） */
	private static final int TIMEOUT_MS = 10000;
	/** 图片最大边长（像素），防止超大图片拖垮渲染线程 */
	private static final int MAX_IMAGE_DIMENSION = 2048;
	/** 单张图片最大像素数（约 16 MiB 的 ARGB 像素），防止边长不大但面积爆炸的图片 */
	private static final long MAX_IMAGE_PIXELS = 4L * 1024L * 1024L;
	/** 下载字节数上限（约 16MB） */
	private static final int MAX_DOWNLOAD_BYTES = 16 * 1024 * 1024;
	/** 下载失败后的重试间隔（毫秒），避免每帧反复请求刷屏日志 */
	private static final long RETRY_INTERVAL_MS = 60_000L;
	/** 同时排队或下载中的 URL 上限。 */
	private static final int MAX_LOADING = 8;
	/** 已缓存纹理的条数 / 字节上限（NativeImage + 显存各一份）。 */
	private static final int MAX_CACHED_IMAGES = 128;
	private static final long MAX_CACHE_BYTES = 64L * 1024L * 1024L;
	/** 仍被当前场景使用的热图片不淘汰，避免超出预算时反复下载/重建；空闲超过该时长的才移除。 */
	private static final long CACHE_IDLE_EVICT_MS = 5000L;
	/** 失败 URL 记录的条数上限，超出后整体清空重新记录。 */
	private static final int MAX_FAILED_URLS = 256;

	private static final ExecutorService DOWNLOAD_EXECUTOR = Executors.newFixedThreadPool(2, runnable -> {
		final Thread thread = new Thread(runnable, "Nanbin WebImage worker");
		thread.setDaemon(true);
		return thread;
	});

	private static final class ImageEntry {
		private final Identifier identifier;
		private final long bytes;
		private long lastUsedAt;

		private ImageEntry(Identifier identifier, long bytes) {
			this.identifier = identifier;
			this.bytes = bytes;
			this.lastUsedAt = System.currentTimeMillis();
		}
	}

	/** url -> 已注册的动态纹理（仅渲染线程读写，accessOrder=true 用作 LRU）。 */
	private final LinkedHashMap<String, ImageEntry> imageCache = new LinkedHashMap<>(32, 0.75F, true);
	private long cachedBytes = 0L;
	/** 正在排队或下载中的 url 集合（去重，避免重复发起请求） */
	private final Set<String> loadingUrls = ConcurrentHashMap.newKeySet();
	/** url -> 上次失败时间戳（毫秒），失败后进入冷却期，冷却期内不重试、不报错 */
	private final Map<String, Long> failedUrls = new ConcurrentHashMap<>();

	private WebImageCache() {
	}

	/** 返回 url 对应的已下载纹理；未下载或失败时返回 null。渲染线程调用。 */
	public Identifier get(String url) {
		if (url == null || url.isEmpty()) {
			return null;
		}
		final ImageEntry entry = imageCache.get(url);
		if (entry != null) {
			entry.lastUsedAt = System.currentTimeMillis();
		}
		return entry == null ? null : entry.identifier;
	}

	/** 请求异步下载 url 的图片。可每帧调用：已在缓存/下载中/失败冷却期内时自动忽略。 */
	public void request(String url) {
		if (url == null || url.isEmpty()) {
			return;
		}
		if (imageCache.containsKey(url) || loadingUrls.contains(url)) {
			return;
		}
		// 失败冷却期内不重试，避免每帧反复下载刷屏报错（最多每分钟一次）
		final Long lastFailedTime = failedUrls.get(url);
		if (lastFailedTime != null && System.currentTimeMillis() - lastFailedTime < RETRY_INTERVAL_MS) {
			return;
		}
		// 队列有上限：超出的请求不排队，等下一次渲染时再尝试（request 每帧都会调用）
		if (loadingUrls.size() >= MAX_LOADING) {
			return;
		}
		loadingUrls.add(url);
		try {
			DOWNLOAD_EXECUTOR.execute(() -> download(url));
		} catch (Throwable t) {
			loadingUrls.remove(url);
			recordFailure(url);
			LOGGER.warn("WebImageCache: could not queue download for {}: {}", url, t.toString());
		}
	}

	/** 移除某 url 的缓存并释放它的 GPU 纹理。 */
	public void forget(String url) {
		if (url == null) {
			return;
		}
		loadingUrls.remove(url);
		failedUrls.remove(url);
		final ImageEntry removed = imageCache.remove(url);
		if (removed != null) {
			cachedBytes -= removed.bytes;
			CustomFontTextureCache.instance.releaseTexture(removed.identifier);
		}
	}

	/** 记录失败时间戳，进入冷却期。 */
	private void recordFailure(String url) {
		if (failedUrls.size() >= MAX_FAILED_URLS && !failedUrls.containsKey(url)) {
			failedUrls.clear();
		}
		failedUrls.put(url, System.currentTimeMillis());
	}

	private void download(String url) {
		boolean handedOff = false;
		InputStream inputStream = null;
		NativeImage nativeImage = null;
		try {
			final HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
			connection.setConnectTimeout(TIMEOUT_MS);
			connection.setReadTimeout(TIMEOUT_MS);
			connection.setInstanceFollowRedirects(true);
			connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Minecraft)");
			connection.setRequestProperty("Accept", "image/png,image/jpeg,image/bmp,*/*");
			connection.connect();

			final int responseCode = connection.getResponseCode();
			if (responseCode < 200 || responseCode >= 300) {
				LOGGER.error("WebImageCache: HTTP {} for {}", responseCode, url);
				recordFailure(url);
				return;
			}

			inputStream = connection.getInputStream();
			final byte[] bytes = readAll(inputStream);
			if (bytes.length > MAX_DOWNLOAD_BYTES) {
				LOGGER.error("WebImageCache: response too large ({} bytes) for {}", bytes.length, url);
				recordFailure(url);
				return;
			}

			final BufferedImage image = ImageIO.read(new ByteArrayInputStream(bytes));
			if (image == null) {
				LOGGER.error("WebImageCache: ImageIO could not decode {} (only png/jpg/bmp are supported)", url);
				recordFailure(url);
				return;
			}
			final long pixels = (long) image.getWidth() * (long) image.getHeight();
			if (image.getWidth() > MAX_IMAGE_DIMENSION || image.getHeight() > MAX_IMAGE_DIMENSION || pixels > MAX_IMAGE_PIXELS) {
				LOGGER.error("WebImageCache: image {} too large ({}x{}), max is {} per side and {} pixels", url, image.getWidth(), image.getHeight(), MAX_IMAGE_DIMENSION, MAX_IMAGE_PIXELS);
				recordFailure(url);
				return;
			}

			nativeImage = FontRenderUtils.toNativeImage(image);
			final NativeImage pixelsImage = nativeImage;
			// 动态纹理必须在渲染线程注册
			MinecraftClient.getInstance().execute(() -> {
				try {
					final Identifier id = CustomFontTextureCache.instance.registerWebTexture(pixelsImage);
					putCache(url, id, (long) pixelsImage.getWidth() * (long) pixelsImage.getHeight() * 4L);
				} catch (Throwable e) {
					LOGGER.error("WebImageCache: failed to register texture for {}", url, e);
					recordFailure(url);
					try {
						pixelsImage.close();
					} catch (Throwable ignored) {
					}
				} finally {
					loadingUrls.remove(url);
				}
			});
			handedOff = true;
		} catch (Exception e) {
			LOGGER.error("WebImageCache: failed to load image from {}", url, e);
			recordFailure(url);
		} finally {
			try {
				if (inputStream != null) {
					inputStream.close();
				}
			} catch (Exception ignored) {
			}
			if (!handedOff) {
				if (nativeImage != null) {
					try {
						nativeImage.close();
					} catch (Throwable ignored) {
					}
				}
				loadingUrls.remove(url);
			}
		}
	}

	/** 渲染线程：写入缓存并按条数/字节预算淘汰最久未使用的纹理。 */
	private void putCache(String url, Identifier identifier, long bytes) {
		final ImageEntry previous = imageCache.put(url, new ImageEntry(identifier, bytes));
		if (previous != null) {
			cachedBytes -= previous.bytes;
			CustomFontTextureCache.instance.releaseTexture(previous.identifier);
		}
		cachedBytes += bytes;
		final Iterator<Map.Entry<String, ImageEntry>> iterator = imageCache.entrySet().iterator();
		final long now = System.currentTimeMillis();
		final int hardEntries = MAX_CACHED_IMAGES * 2;
		final long hardBytes = MAX_CACHE_BYTES * 2L;
		final boolean hardLimit = imageCache.size() > hardEntries || cachedBytes > hardBytes;
		final int targetEntries = hardLimit ? hardEntries : MAX_CACHED_IMAGES;
		final long targetBytes = hardLimit ? hardBytes : MAX_CACHE_BYTES;
		while (iterator.hasNext() && (imageCache.size() > targetEntries || cachedBytes > targetBytes)) {
			final Map.Entry<String, ImageEntry> entry = iterator.next();
			if (imageCache.size() <= 1 || entry.getKey().equals(url)) {
				continue;
			}
			if (!hardLimit && now - entry.getValue().lastUsedAt < CACHE_IDLE_EVICT_MS) {
				continue;
			}
			iterator.remove();
			cachedBytes -= entry.getValue().bytes;
			CustomFontTextureCache.instance.releaseTexture(entry.getValue().identifier);
		}
	}

	private static byte[] readAll(InputStream inputStream) throws Exception {
		final ByteArrayOutputStream outputStream = new ByteArrayOutputStream();
		final byte[] buffer = new byte[8192];
		int read;
		while ((read = inputStream.read(buffer)) != -1) {
			outputStream.write(buffer, 0, read);
			if (outputStream.size() > MAX_DOWNLOAD_BYTES) {
				throw new Exception("Response too large");
			}
		}
		return outputStream.toByteArray();
	}
}
