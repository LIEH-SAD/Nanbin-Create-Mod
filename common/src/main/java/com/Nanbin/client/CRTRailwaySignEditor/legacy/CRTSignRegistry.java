package com.Nanbin.client.CRTRailwaySignEditor.legacy;

import com.Nanbin.Init;
import com.Nanbin.client.Drawing.SignTextStyleConfig;
import com.Nanbin.client.Drawing.SignTextStyleConfig.SignTextStyle;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import org.mtr.client.CustomResourceLoader;
import org.mtr.resource.SignResource;

import org.jetbrains.annotations.Nullable;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 本 mod 自定义导视标志（{@code nanbin:crt_signs.json}）的注册表 —— <b>MTR 4.1 适配版</b>。
 *
 * <p><b>与 1.20.1（MTR 3.6.3）实现的区别（重要）：</b></p>
 * <ul>
 *   <li>3.6.3 没有独立标志缓存，标志必须由本类解析后 {@code putAll} 进
 *       {@code CustomResources.CUSTOM_SIGNS}，并自行调 {@code registerReloadListener} 注册重载；
 *       4.1 的标志资源由 MTR 自己的 {@code CustomResourceLoader.reload()} 统一加载
 *       （本工程的 {@code com.Nanbin.mixin.CustomResourceLoaderMixin} 在 reload 末尾把
 *       {@code assets/nanbin/signs.json} 追加进去），查询入口是
 *       {@link CustomResourceLoader#getSignById(String)}。</li>
 *   <li>因此本类不再自建 {@code CustomSign} 对象，也不再写 MTR 的内部 map；
 *       {@link #getSign(String)} 直接委派给 MTR —— 这样贴图、{@code flipTexture}/{@code small}/
 *       底色等字段永远与 MTR 解析结果一致，不会出现「编辑器里对、世界里错」。</li>
 *   <li>本类保留的职责只有 4.1 下 MTR 不提供的三件事：
 *       ① 每个标志的 {@code whitelist}（决定它是否出现在 CRT 类导视上）；
 *       ② 哪些 id 来自「本 mod 追加」而不是内置图标（编辑器左栏分组用）；
 *       ③ 本 mod 私有的文字样式键（{@link SignTextStyleConfig}，MTR 不识别）。</li>
 * </ul>
 *
 * <p>标志是否出现由 crt_signs.json 里新增的 {@code whitelist} 数组决定：只有显式列出
 * {@code "crt"} 的标志才会出现在 CRT 类导视（CRT 铁路指示牌、墙挂牌、站名牌、导向牌等）上。</p>
 */
public final class CRTSignRegistry {

	/** whitelist 取值：CRT 类导视。 */
	public static final String SURFACE_CRT = "crt";

	private static final Identifier SIGNS_ID = Identifier.of("nanbin", "crt_signs.json");
	/** 旧文件名（重命名前）：继续支持旧追加包。 */
	private static final Identifier LEGACY_SIGNS_ID = Identifier.of("nanbin", "signs.json");
	/** 本 mod 方块类的包名前缀，用于识别「CRT 类导视」。 */
	private static final String NANBIN_BLOCK_PACKAGE_PREFIX = "com.Nanbin.";

	/** signId → 白名单（只记 id，标志本体由 MTR 提供）。 */
	private static final Map<String, Set<String>> WHITELISTS = new LinkedHashMap<>();
	/** 代码内置的 27 个基础图标 id（与编辑器网页图标一一对应）。 */
	private static final Set<String> BUILT_IN_IDS = new LinkedHashSet<>();
	/** 所有从 signs JSON（旧单文件或追加包目录）加载的 id。 */
	private static final Set<String> JSON_IDS = new LinkedHashSet<>();

	private CRTSignRegistry() {
	}

	/**
	 * 4.1 下无需注册任何重载监听器：标志由 MTR 的 {@code CustomResourceLoader.reload()} 统一加载。
	 * 保留该方法是为了让客户端初始化代码（{@code InitClient}）在 1.20.1 / 4.1 之间共用同一行调用。
	 */
	public static void register() {
		Init.LOGGER.debug("CRTSignRegistry: MTR 4.1 loads sign resources itself; no listener registered.");
	}

	/** 资源重载时调用：重新读取白名单与文字样式（标志本体仍由 MTR 提供）。 */
	public static void reload() {
		WHITELISTS.clear();
		BUILT_IN_IDS.clear();
		JSON_IDS.clear();
		SignTextStyleConfig.clear();

		final MinecraftClient client = MinecraftClient.getInstance();
		final ResourceManager resourceManager = client == null ? null : client.getResourceManager();
		if (resourceManager == null) {
			return;
		}

		// 1) 旧文件名兼容资源（assets/nanbin/signs.json）
		try {
			for (final Resource resource : resourceManager.getAllResources(LEGACY_SIGNS_ID)) {
				loadResource(resource, LEGACY_SIGNS_ID, false, false);
			}
		} catch (Exception e) {
			Init.LOGGER.error("Failed to load legacy railway signs from {}", LEGACY_SIGNS_ID, e);
		}

		// 2) 与编辑器网页图标一一对应的内置图标：覆盖旧文件中的同名定义，始终可用
		try {
			loadSigns(JsonParser.parseString(CRTBuiltInSignIcons.JSON), true, false);
		} catch (Exception e) {
			Init.LOGGER.error("Failed to load built-in CRT sign icons", e);
		}

		// 3) CRT 专属文字牌预设：CRTPresetCatalog 中的 49 个 ID 由此提供白名单与文字样式
		try {
			for (final Resource resource : resourceManager.getAllResources(SIGNS_ID)) {
				loadResource(resource, SIGNS_ID, false, false);
			}
		} catch (Exception e) {
			Init.LOGGER.error("Failed to load custom railway signs from {}", SIGNS_ID, e);
		}

		// 4) 追加包目录：任意命名空间的 assets/<namespace>/crt_signs/*.json
		//    （不声明 whitelist 时默认启用 crt，方便第三方追加包直接使用）
		try {
			for (final Map.Entry<Identifier, Resource> entry : resourceManager.findResources("crt_signs",
					path -> path.getPath().endsWith(".json")).entrySet()) {
				loadResource(entry.getValue(), entry.getKey(), false, true);
			}
		} catch (Exception e) {
			Init.LOGGER.error("Failed to load CRT sign add-on packs", e);
		}

		Init.LOGGER.info("Loaded CRT sign metadata: {} ids ({} enabled for CRT signage, {} add-on ids)",
				WHITELISTS.size(), countCrtSigns(), JSON_IDS.size());
	}

	/** 解析单个资源文件；单个文件失败不影响其余文件。 */
	private static void loadResource(Resource resource, Identifier identifier, boolean builtIn, boolean defaultCrtWhitelist) {
		try (InputStream inputStream = resource.getInputStream()) {
			loadSigns(JsonParser.parseReader(new InputStreamReader(inputStream, StandardCharsets.UTF_8)), builtIn, defaultCrtWhitelist);
		} catch (Exception e) {
			Init.LOGGER.error("Failed to load custom railway signs from {}", identifier, e);
		}
	}

	/** 解析一份 signs JSON（结构同 crt_signs.json），登记白名单与文字样式。 */
	private static void loadSigns(@Nullable JsonElement element, boolean builtIn, boolean defaultCrtWhitelist) {
		if (element == null || !element.isJsonObject()) {
			return;
		}
		final JsonObject root = element.getAsJsonObject();
		if (!root.has("signs") || !root.get("signs").isJsonArray()) {
			return;
		}
		for (final JsonElement signElement : root.getAsJsonArray("signs")) {
			if (signElement == null || !signElement.isJsonObject()) {
				continue;
			}
			final JsonObject signReader = signElement.getAsJsonObject();
			// MTR 的默认标志 id 以 "!" 前缀标记，signId 会去掉该前缀
			final String rawId = getString(signReader, "id", "");
			final String signId = rawId.startsWith("!") ? rawId.substring(1) : rawId;
			if (signId.isEmpty()) {
				continue;
			}

			final Set<String> whitelist = new LinkedHashSet<>();
			if (signReader.has("whitelist") && signReader.get("whitelist").isJsonArray()) {
				for (final JsonElement valueElement : signReader.getAsJsonArray("whitelist")) {
					final String value = valueElement != null && valueElement.isJsonPrimitive() ? valueElement.getAsString() : null;
					if (value != null && !value.trim().isEmpty()) {
						whitelist.add(value.trim().toLowerCase(Locale.ROOT));
					}
				}
			}
			if (defaultCrtWhitelist && whitelist.isEmpty()) {
				whitelist.add(SURFACE_CRT);
			}
			WHITELISTS.put(signId, whitelist);
			if (builtIn) {
				BUILT_IN_IDS.add(signId);
			} else {
				JSON_IDS.add(signId);
			}
			// 自定义文字样式（MTR 不识别这些键，只由本 mod 使用）
			SignTextStyleConfig.put(signId, new SignTextStyle(
					SignTextStyleConfig.parseColor(getString(signReader, "textColor", "")),
					(float) getDouble(signReader, "textSize", 1.0),
					getBool(signReader, "textBold", false)
			));
		}
	}

	/** 所有已加载的标志 id（内置 + 旧单文件 + 追加包），按字母序。 */
	public static List<String> getAllSignIds() {
		final List<String> ids = new ArrayList<>(WHITELISTS.keySet());
		Collections.sort(ids);
		return ids;
	}

	/** 从 signs JSON（旧单文件或追加包）加载、且不在代码内置表里的额外标志 id。 */
	public static List<String> getExtraSignIds() {
		final List<String> ids = new ArrayList<>();
		for (final String signId : JSON_IDS) {
			if (!BUILT_IN_IDS.contains(signId)) {
				ids.add(signId);
			}
		}
		Collections.sort(ids);
		return ids;
	}

	/** 追加包标志在编辑器里的显示名：优先用标志的自定义文字，否则用 id 美化。 */
	public static String getSignLabel(String signId) {
		final SignResource sign = getSign(signId);
		if (sign != null) {
			try {
				final String value = sign.getCustomText();
				if (value != null && !value.trim().isEmpty()) {
					// customText 用 "|" 分隔中英文，显示名里换成 " / " 更易读
					return value.trim().replace("|", " / ");
				}
			} catch (Exception ignored) {
			}
		}
		String label = signId == null ? "" : signId;
		if (label.startsWith("crt_")) {
			label = label.substring(4);
		} else if (label.startsWith("nanbin_")) {
			label = label.substring(7);
		}
		return label.replace('_', ' ');
	}

	/**
	 * 取标志资源。4.1 下委派 MTR 的查询缓存（{@link CustomResourceLoader#getSignById(String)}），
	 * 保证编辑器预览与世界渲染拿到的是同一个 {@link SignResource}。
	 *
	 * @return 标志；不存在时返回 null
	 */
	@Nullable
	public static SignResource getSign(String signId) {
		if (signId == null || signId.isEmpty()) {
			return null;
		}
		try {
			return CustomResourceLoader.getSignById(signId);
		} catch (Exception ignored) {
			return null;
		}
	}

	/**
	 * 指定标志是否允许出现在某类导视上。
	 *
	 * <p>严格按 whitelist 判断：必须显式列出 surface 才启用；未声明/空数组的标志不会被
	 * 任何导视启用（避免默认放行后混进原版导视牌）。</p>
	 */
	public static boolean isAllowed(String signId, String surface) {
		if (signId == null || surface == null) {
			return false;
		}
		final Set<String> whitelist = WHITELISTS.get(signId);
		return whitelist != null && whitelist.contains(surface);
	}

	/** 指定导视类型可选的标志 id（按字母序）。 */
	public static List<String> getSignIdsFor(String surface) {
		final List<String> signIds = new ArrayList<>();
		for (final String signId : WHITELISTS.keySet()) {
			if (isAllowed(signId, surface)) {
				signIds.add(signId);
			}
		}
		Collections.sort(signIds);
		return signIds;
	}

	/** 把指定导视类型可选的标志追加到编辑界面的标志列表里（已存在的跳过）。 */
	public static void appendSignsFor(List<String> target, String surface) {
		if (target == null) {
			return;
		}
		for (final String signId : getSignIdsFor(surface)) {
			if (!target.contains(signId)) {
				target.add(signId);
			}
		}
	}

	/**
	 * 判断该坐标上的方块是否属于本 mod 的 CRT 类导视。
	 * 本 mod 的方块都在 {@code com.Nanbin} 包下，原版 MTR 导视牌是 {@code org.mtr.block.*} 下的类，
	 * 因此按包名判断可以覆盖现在和以后新增的所有 CRT 导视方块。
	 */
	public static boolean isCrtSignPosition(BlockPos pos) {
		if (pos == null) {
			return false;
		}
		try {
			final MinecraftClient client = MinecraftClient.getInstance();
			final ClientWorld world = client == null ? null : client.world;
			if (world == null) {
				return false;
			}
			final Object block = world.getBlockState(pos).getBlock();
			return block != null && block.getClass().getName().startsWith(NANBIN_BLOCK_PACKAGE_PREFIX);
		} catch (Exception e) {
			Init.LOGGER.warn("Failed to detect CRT sign block at {}", pos, e);
			return false;
		}
	}

	/** 代码内置图标 id 集合（编辑器左栏「图标」分组用）。 */
	public static Set<String> getBuiltInIds() {
		return Collections.unmodifiableSet(BUILT_IN_IDS);
	}

	private static long countCrtSigns() {
		return WHITELISTS.keySet().stream().filter(signId -> isAllowed(signId, SURFACE_CRT)).count();
	}

	private static String getString(@Nullable JsonObject json, String key, String fallback) {
		try {
			if (json != null && json.has(key) && !json.get(key).isJsonNull()) {
				return json.get(key).getAsString();
			}
		} catch (Exception ignored) {
		}
		return fallback;
	}

	private static boolean getBool(@Nullable JsonObject json, String key, boolean fallback) {
		try {
			if (json != null && json.has(key) && !json.get(key).isJsonNull()) {
				return json.get(key).getAsBoolean();
			}
		} catch (Exception ignored) {
		}
		return fallback;
	}

	private static double getDouble(@Nullable JsonObject json, String key, double fallback) {
		try {
			if (json != null && json.has(key) && !json.get(key).isJsonNull()) {
				return json.get(key).getAsDouble();
			}
		} catch (Exception ignored) {
		}
		return fallback;
	}
}
