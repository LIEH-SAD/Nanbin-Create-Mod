package com.Nanbin.client.Drawing;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderPhase;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.Identifier;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * CRT 导视类贴图（站名牌、站名带、线路牌、线路图、JS 画布等）统一使用的自发光渲染层。
 *
 * <p>IDrawing.drawTexture 按「位置 / 颜色 / UV / 光 / 法线」写顶点。这里使用没有 overlay 的
 * {@link VertexFormats#POSITION_COLOR_TEXTURE_LIGHT_NORMAL}；BufferVertexConsumer 会安全忽略
 * IDrawing 多写的 overlay 调用。程序使用原版 {@link RenderPhase#BEACON_BEAM_PROGRAM}
 * （信标光柱的 fullbright 程序）：不做方向光衰减、不采样 lightmap，牌面颜色与编辑器预览一致。</p>
 *
 * <p><b>不能改用自建 core shader。</b>Iris 光影包启用时，Iris 的 MixinShaderInstance.apply 会对
 * 非 Iris 的 ShaderProgram 调用 DepthColorStorage.disableDepthColor()，把颜色和深度写入全部关闭，
 * 导致使用该程序的牌面在光影下完全不可见。必须使用 Iris 的 MixinGameRenderer 会覆写的原版
 * program（如 BEACON_BEAM_PROGRAM）；这与 1.19.2 的 NEW_ENTITY_SHADER、mtr4.0 的 MTR 发光层同理。</p>
 *
 * <p>层参数：半透明混合 + 写深度（ALL_MASK，底板与内容、不同牌面重叠时顺序稳定）+ 关背面剔除；
 * 不采样 lightmap / overlay。层按贴图缓存（命中路径无锁），并限制在 2048 条，
 * 避免动态贴图不断重建 Identifier 时缓存无限增长；满额时淘汰四分之一，活跃贴图会按需重建。</p>
 */
public final class CrtRenderLayers {

	/** 「无元素」牌面的底板色：整块纯 #313131。 */
	public static final int EMPTY_PLATE_COLOR = 0xFF313131;

	private static final int MAX_LAYER_CACHE = 2048;
	private static final Map<Identifier, RenderLayer> PLATE = new ConcurrentHashMap<>(256);
	private static final Object PLATE_LOCK = new Object();

	private CrtRenderLayers() {
	}

	/** 自发光半透明实体层：牌面底板、烘焙内容、图标、站名带、JS 画布都用它。 */
	public static RenderLayer emissive(Identifier texture) {
		final RenderLayer cached = PLATE.get(texture);
		if (cached != null) {
			return cached;
		}
		synchronized (PLATE_LOCK) {
			RenderLayer layer = PLATE.get(texture);
			if (layer == null) {
				if (PLATE.size() >= MAX_LAYER_CACHE) {
					final Iterator<Map.Entry<Identifier, RenderLayer>> iterator = PLATE.entrySet().iterator();
					for (int removed = MAX_LAYER_CACHE / 4; removed > 0 && iterator.hasNext(); removed--) {
						iterator.next();
						iterator.remove();
					}
				}
				layer = createPlate(texture);
				PLATE.put(texture, layer);
			}
			return layer;
		}
	}

	private static RenderLayer createPlate(Identifier texture) {
		return RenderLayer.of(
				"nanbin_crt_sign_plate",
				VertexFormats.POSITION_COLOR_TEXTURE_LIGHT_NORMAL,
				VertexFormat.DrawMode.QUADS,
				256,
				false,
				true,
				RenderLayer.MultiPhaseParameters.builder()
						.program(RenderPhase.BEACON_BEAM_PROGRAM)
						.texture(new RenderPhase.Texture(texture, false, false))
						.transparency(RenderPhase.TRANSLUCENT_TRANSPARENCY)
						.writeMaskState(RenderPhase.ALL_MASK)
						.cull(RenderPhase.DISABLE_CULLING)
						.lightmap(RenderPhase.DISABLE_LIGHTMAP)
						.overlay(RenderPhase.DISABLE_OVERLAY_COLOR)
						.build(false));
	}
}
