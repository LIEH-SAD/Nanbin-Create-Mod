package com.Nanbin.client.Drawing;

import net.minecraft.client.render.RenderLayer;
import net.minecraft.util.Identifier;

/**
 * CRT 导视类「手写顶点」绘制统一使用的渲染层。
 *
 * <p><b>规则：凡是把实体格式顶点直接写进 {@link net.minecraft.client.render.VertexConsumer}
 * （{@code IDrawing.drawTexture} 是最典型的一处）的地方，必须使用实体顶点格式的层，
 * 例如 {@link RenderLayer#getEntityTranslucent} / {@link RenderLayer#getEntityCutout}。</b></p>
 *
 * <p><b>颜色必须用自发光层（emissive），不要用普通实体层。</b>
 * 普通实体层跑的是 {@code rendertype_entity_translucent}：片元着色器会按顶点法线做
 * {@code minecraft_mix_light} 方向光衰减。导视牌的顶点法线来自朝向（{@code IDrawing} 按
 * {@code facing} 写 normal），朝北/朝南的面会被压到约 0.73，白色底板就变成 #BABABA 的灰，
 * 黄色底板变成 #B89D00 —— 也就是「颜色发灰」。自发光层
 * {@link RenderLayer#getEntityTranslucentEmissive} 不做 mix_light、也不采样 lightmap，
 * 只做 {@code texture * vertexColor}，因此牌面颜色与编辑器预览完全一致，且夜间自发光。</p>
 *
 * <p><b>不要用 {@code mtr.render.MoreRenderLayers.getLight(texture, ...)}。</b>
 * 它实际返回 {@code RenderLayer.getBeaconBeam(texture, ...)}：信标光柱层，
 * 顶点格式是方块格式（没有 overlay / normal），{@code writeMaskState(COLOR_MASK)} 不写深度、
 * 且关闭背面剔除。把实体格式的顶点写进这一层，轻则底板与内容的深度关系错乱，
 * 重则在部分显卡/驱动组合上把整块牌面画成死白（3.6.3 时期现场反馈过的「一片白」），
 * 而且该方法的缓存键在 MTR 各小版本间会变化，属于跨版本不稳定 API。</p>
 */
public final class CrtRenderLayers {

	/** 「无元素」牌面的底板色：整块纯 #313131。 */
	public static final int EMPTY_PLATE_COLOR = 0xFF313131;

	private CrtRenderLayers() {
	}

	/**
	 * 自发光半透明实体层：牌面底板、烘焙内容、图标、站名带、JS 画布都用它。
	 *
	 * <p>透明像素按 alpha 混合；自发光意味着不受世界光照/方向光影响，颜色即设计值。</p>
	 */
	public static RenderLayer emissive(Identifier texture) {
		return RenderLayer.getEntityTranslucentEmissive(texture);
	}
}
