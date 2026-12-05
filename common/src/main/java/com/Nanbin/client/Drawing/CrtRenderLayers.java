package com.Nanbin.client.Drawing;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderPhase;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;

import java.util.function.Function;

/**
 * CRT 导视类「手写顶点」绘制统一使用的渲染层。
 *
 * <p><b>规则：凡是把实体格式顶点直接写进 {@link net.minecraft.client.render.VertexConsumer}
 * （{@code IDrawing.drawTexture} 是最典型的一处）的地方，必须使用实体顶点格式的层
 * （{@code POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL}）：
 * {@code IDrawing.drawTexture} 会依次写 vertex / color / texture / overlay / light / normal，
 * 换成方块格式的层（如信标光柱层）会让 36 字节的顶点被按 24 字节解释，颜色与深度全部错乱。</b></p>
 *
 * <p><b>颜色：不能直接复用 vanilla 的 {@code RenderLayer#getEntityTranslucentEmissive}。</b>
 * 1.19.2 的 {@code rendertype_entity_translucent_emissive.vsh} 与普通实体层共用同一套顶点着色器逻辑，
 * 仍然执行 {@code minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color)}：
 * 片元虽然不采样 lightmap，但顶点色已经被按法线压暗。导视牌的法线来自朝向，
 * 朝北/朝南的面会被压到约 0.73（白底板 → #BABABA，黄底板 → #B89D00），朝东/朝西更暗，
 * 这就是「真实渲染的游戏画面发灰」。</p>
 *
 * <p>这里改用 vanilla 的 {@code rendertype_entity_alpha} 之外的 <b>{@code new_entity}</b> 程序
 * （{@link RenderPhase#NEW_ENTITY_SHADER}）：它的顶点格式同样是实体格式
 * （Position / Color / UV0 / UV1 / UV2 / Normal），但顶点着色器只是原样透传，
 * <b>不做 {@code minecraft_mix_light}</b>；片元着色器为
 * {@code texture(Sampler0, UV0) * vertexColor * ColorModulator}，
 * 既不采样 lightmap 也不做方向光衰减。牌面颜色因此等于设计值（白底板就是 #FFFFFF），
 * 与编辑器预览一致，并且夜间自发光。</p>
 *
 * <p>层参数：半透明混合 + 写深度 + 关背面剔除。
 * 写深度是必须的——{@code RenderLayer#getBeaconBeam} 那类层 {@code writeMaskState(COLOR_MASK)}
 * 不写深度，底板与内容的先后关系会随绘制顺序漂移。</p>
 */
public final class CrtRenderLayers {

	/** 「无元素」牌面的底板色：整块纯 #313131。 */
	public static final int EMPTY_PLATE_COLOR = 0xFF313131;

	/**
	 * 牌面层缓存：层之间只有贴图不同。
	 *
	 * <p>{@link RenderLayer#of} 每次调用都会新建一个 MultiPhase（各自带 BufferBuilder），
	 * 渲染线程上每帧新建会持续泄漏显存，因此按贴图记忆化。</p>
	 */
	private static final Function<Identifier, RenderLayer> PLATE = Util.memoize(CrtRenderLayers::createPlate);

	private CrtRenderLayers() {
	}

	/** 自发光半透明实体层：牌面底板、烘焙内容、图标、站名带、JS 画布都用它。 */
	public static RenderLayer emissive(Identifier texture) {
		return PLATE.apply(texture);
	}

	private static RenderLayer createPlate(Identifier texture) {
		return RenderLayer.of(
				"nanbin_crt_sign_plate",
				// 与 IDrawing.drawTexture 写出的顶点格式完全一致（position + color + uv + overlay + light + normal）。
				VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL,
				VertexFormat.DrawMode.QUADS,
				256,
				false,
				true,
				RenderLayer.MultiPhaseParameters.builder()
						// new_entity：实体顶点格式 + 顶点着色器不做 mix_light + 片元只做 texture * vertexColor。
						.shader(RenderPhase.NEW_ENTITY_SHADER)
						.texture(new RenderPhase.Texture(texture, false, false))
						.transparency(RenderPhase.TRANSLUCENT_TRANSPARENCY)
						.cull(RenderPhase.DISABLE_CULLING)
						.lightmap(RenderPhase.DISABLE_LIGHTMAP)
						.overlay(RenderPhase.DISABLE_OVERLAY_COLOR)
						.build(false));
	}
}
