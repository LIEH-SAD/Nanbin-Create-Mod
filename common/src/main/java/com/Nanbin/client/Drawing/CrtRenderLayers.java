package com.Nanbin.client.Drawing;

import com.Nanbin.Init;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gl.ShaderProgram;
import net.minecraft.client.render.GameRenderer;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.RenderPhase;
import net.minecraft.client.render.VertexFormat;
import net.minecraft.client.render.VertexFormats;
import net.minecraft.util.Identifier;
import net.minecraft.util.Util;

import java.io.IOException;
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
 * <p><b>颜色：不能直接复用 vanilla 的 {@link RenderLayer#getEntityTranslucentEmissive}。</b>
 * 它的程序 {@code rendertype_entity_translucent_emissive} 虽然片元不采样 lightmap，
 * 但顶点着色器仍然执行
 * {@code minecraft_mix_light(Light0_Direction, Light1_Direction, Normal, Color)}：
 * 顶点色已经被按法线压暗。导视牌的法线来自朝向，朝北/朝南的面会被压到约 0.73
 * （白底板 → #BABABA，黄底板 → #B89D00），朝东/朝西更暗 —— 这就是「真实渲染的游戏画面发灰」。</p>
 *
 * <p><b>1.20.1 与 1.19.2 的差别（务必注意，不能照抄 1.19.2 的写法）：</b>
 * 1.19.2 可以直接用 {@code RenderPhase.NEW_ENTITY_SHADER}（程序 {@code new_entity}：
 * 实体顶点格式 + 顶点着色器原样透传、不做 mix_light）。<b>1.20.1 已经删掉了 {@code new_entity}：
 * {@code RenderPhase} 里没有任何 {@code NEW_ENTITY_SHADER} 字段，客户端 jar 的
 * {@code assets/minecraft/shaders/core/} 下也没有 {@code new_entity.vsh/.fsh/.json}。</b>
 * 1.20.1 现存的实体格式程序里，{@code rendertype_entity_no_outline} / {@code ..._decal} 都做
 * mix_light 且采样 lightmap，{@code rendertype_entity_alpha} 虽然顶点透传但片元只用纹理、
 * 丢掉顶点色（牌面的颜色常量全部靠顶点色），都不能用。</p>
 *
 * <p>因此这里自带一份 core shader：{@code nanbin_crt_sign_emissive}（资源在
 * {@code assets/minecraft/shaders/core/} 下 —— 1.20.1 的 {@link ShaderProgram} 用
 * {@code new Identifier("shaders/core/" + name + ".json")} 定位程序，
 * 阶段文件同样是在 minecraft 命名空间下解析，无法放进 mod 自己的命名空间，
 * 故文件名加 {@code nanbin_} 前缀避免与其它模组撞名）。
 * 它的顶点着色器与 {@code new_entity} 语义一致：实体顶点格式、只做
 * {@code ProjMat * ModelViewMat * Position}，{@code vertexColor = Color}，
 * <b>不做 mix_light</b>；片元着色器为
 * {@code texture(Sampler0, UV0) * vertexColor * ColorModulator}，
 * 既不采样 lightmap 也不做方向光衰减。牌面颜色因此等于设计值（白底板就是 #FFFFFF），
 * 与编辑器预览一致，并且夜间自发光。</p>
 *
 * <p><b>为什么自建程序不需要 Mixin：</b>1.20.1 的 {@code RenderLayer#draw} 走
 * {@code BufferRenderer.drawWithGlobalProgram}，最终调用
 * {@code VertexBuffer.draw(modelView, projection, RenderSystem.getShader())}，
 * 由 {@code VertexBuffer.drawInternal} 给<b>当前绑定的任意</b> ShaderProgram 设置
 * ModelViewMat / ProjMat / ColorModulator / FogStart / FogEnd 以及各 Sampler。
 * 所以只要 {@link RenderPhase.ShaderProgram} 的 supplier 提供我们自己的程序实例即可，
 * 不必把它塞进 {@code GameRenderer} 那张只预加载 vanilla 名字的 program 表。</p>
 *
 * <p>层参数：半透明混合 + 写深度 + 关背面剔除（与 1.19.2 已实机验证的版本一致）。
 * 写深度是默认值 {@code ALL_MASK} —— {@code RenderLayer#getBeaconBeam} 那类层
 * {@code writeMaskState(COLOR_MASK)} 不写深度，底板与内容的先后关系会随绘制顺序漂移。</p>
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

	/** 自带 core shader 的程序名（对应 assets/minecraft/shaders/core/nanbin_crt_sign_emissive.json）。 */
	private static final String PLATE_PROGRAM_NAME = "nanbin_crt_sign_emissive";

	/**
	 * 牌面层缓存：层之间只有贴图不同。
	 *
	 * <p>{@link RenderLayer#of} 每次调用都会新建一个 MultiPhase（各自带 BufferBuilder），
	 * 渲染线程上每帧新建会持续泄漏显存，因此按贴图记忆化。</p>
	 */
	private static final Function<Identifier, RenderLayer> PLATE = Util.memoize(CrtRenderLayers::createPlate);

	/**
	 * 我们自己的 shader 程序。层里只放 {@code Supplier}，每次绘制时再取，
	 * 这样资源重载（F3+T、改资源包）后会自动换成新程序，不会拿到已失效的 GL 句柄。
	 */
	private static ShaderProgram plateProgram;

	/**
	 * 资源重载标记：vanilla 每次重载都会重建 {@code rendertype_entity_translucent_emissive} 程序，
	 * 实例身份一变就说明该重建我们自己的程序了（1.20.1 的 {@link ShaderProgram} 没有版本号可用）。
	 */
	private static ShaderProgram plateProgramReloadMarker;

	private CrtRenderLayers() {
	}

	/**
	 * 自发光半透明实体层：牌面底板、烘焙内容、图标、站名带、JS 画布都用它。
	 *
	 * <p>透明像素按 alpha 混合；不做方向光衰减、不采样 lightmap，颜色即设计值。</p>
	 */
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
						// 1.20.1 的这个方法叫 program（1.19.2 叫 shader），参数类型是 RenderPhase.ShaderProgram。
						// 程序本身：实体顶点格式 + 顶点着色器不做 mix_light + 片元只做 texture * vertexColor。
						.program(new RenderPhase.ShaderProgram(CrtRenderLayers::plateProgram))
						.texture(new RenderPhase.Texture(texture, false, false))
						.transparency(RenderPhase.TRANSLUCENT_TRANSPARENCY)
						// 关剔除：导视牌会从背面被看到（双面排版、玻璃后视角）。
						.cull(RenderPhase.DISABLE_CULLING)
						// 不采样 lightmap：牌面自发光，夜间/隧道内亮度不随方块光照变化。
						.lightmap(RenderPhase.DISABLE_LIGHTMAP)
						.overlay(RenderPhase.DISABLE_OVERLAY_COLOR)
						// false = OutlineMode.NONE。写深度用 builder 默认的 ALL_MASK，不要改成 COLOR_MASK。
						.build(false));
	}

	/**
	 * 取牌面程序；首次绘制时创建，资源重载后自动重建。
	 *
	 * <p>创建失败（自带 shader 资源缺失、驱动拒绝编译）时回退到 vanilla 自发光程序：
	 * 颜色会重新变成 #BABABA 级别的灰，但不会崩客户端，也不会画成死白。</p>
	 */
	private static ShaderProgram plateProgram() {
		final ShaderProgram vanillaEmissive = GameRenderer.getRenderTypeEntityTranslucentEmissiveProgram();
		final ShaderProgram cached = plateProgram;

		if (cached != null && plateProgramReloadMarker == vanillaEmissive) {
			return cached;
		}

		final MinecraftClient client = MinecraftClient.getInstance();
		if (client == null || client.getResourceManager() == null) {
			return vanillaEmissive;
		}

		try {
			final ShaderProgram created = new ShaderProgram(
					client.getResourceManager(),
					PLATE_PROGRAM_NAME,
					// 顶点格式必须和 RenderLayer.of 里声明的一模一样，否则属性位置对不上。
					VertexFormats.POSITION_COLOR_TEXTURE_OVERLAY_LIGHT_NORMAL);
			plateProgram = created;
			plateProgramReloadMarker = vanillaEmissive;
			Init.LOGGER.info("[Nanbin] CRT sign plate shader compiled: {}", PLATE_PROGRAM_NAME);
			return created;
		} catch (IOException | RuntimeException e) {
			Init.LOGGER.error("[Nanbin] failed to build CRT sign plate shader {}, falling back to vanilla emissive (colors will look darkened): {}", PLATE_PROGRAM_NAME, e.toString());
			plateProgram = null;
			plateProgramReloadMarker = vanillaEmissive;
			return vanillaEmissive;
		}
	}
}
