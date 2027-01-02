package com.Nanbin.client.Render;

import com.Nanbin.Init;
import com.Nanbin.Registry.RegBlock.BlockCRTExitSign;
import com.Nanbin.client.Drawing.CrtRenderLayers;
import com.Nanbin.client.Drawing.CustomFontTextureCache;
import com.Nanbin.client.Drawing.ExitSignRenderer;
import com.Nanbin.mapping.MtrData;
import com.Nanbin.packet.ClientPacketHelper;
import mtr.client.IDrawing;
import mtr.data.Station;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import net.minecraft.world.World;
import org.joml.Quaternionf;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * CRT 出口指示牌渲染器：只在最下层（{@link BlockCRTExitSign.Part#BOTTOM}）方块实体上
 * 一次性绘制覆盖四格的整张牌面。
 *
 * <p><b>牌面尺寸</b>：模型四段纯黑面拼成 13.37 px 宽 × 47 px 高（相对最下层方块原点：
 * bottom 格 y 11..16、middle_down 格 y 16..32、middle_top 格 y 32..48、top 格 y 48..58，
 * 连续 47 px；自下向上依次为 bottom、middle_down、middle_top、top 四格），
 * 贴图比例 163:573，与参考图黄面比例一致。bottom 格底部留空 9.685 px、
 * top 格顶部留空 4.685 px，牌面上下沿各有一条 1.315 px 高的横向深灰压条。</p>
 *
 * <p><b>坐标系</b>：{@code FACING} 指向墙内，可见正面为其反方向。与站名牌/贴墙牌一致的
 * 矩阵写法：{@code translate(0.5, yCenter, 0.5) → rotateY(-facing.asRotation()) →
 * rotateZ(180) → translate(0, 0, Z_FACE)}，其中局部 +Z 对应 {@code FACING} 方向，
 * 模型黑色面在方块中心沿 FACING 方向 0.375 格（= 2 px，与 0.5 - 2/16 等值）处，
 * 牌面再向可见侧外移 0.003125 避免 z-fighting。</p>
 *
 * <p>局部坐标 x 向右、y 向下，牌面水平居中；
 * 锚点 y 取整块牌中心：黑面相对 bottom 格从 y = 11 px 到 y = 58 px，中心 34.5 px = 2.15625 格。</p>
 */
public class RenderCRTExitSign implements BlockEntityRenderer<BlockCRTExitSign.BlockEntity> {

	private static final float PANEL_WIDTH = 13.37F / 16.0F;
	private static final float PANEL_HEIGHT = 47.0F / 16.0F;
	/** 牌面垂直中心：黑面相对 bottom 格 y 11..58 px，中心 34.5 px。 */
	private static final float PANEL_CENTER_Y = 34.5F / 16.0F;
	/**
	 * 牌面沿 FACING（指向墙内）方向的偏移。模型黑色面在 z = 2 px = 0.125 格，
	 * 方块中心 z = 0.5，因此相对中心沿 FACING 为 0.375 格；再向可见侧外移 0.003125 防闪烁。
	 */
	private static final float Z_FACE = 0.375F - 0.003125F;

	private static final int MAX_LIGHT = 15728880;

	public RenderCRTExitSign(BlockEntityRendererFactory.Context context) {
	}

	@Override
	public void render(BlockCRTExitSign.BlockEntity entity, float tickDelta, MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, int overlay) {
		try {
			renderInner(entity, matrices, vertexConsumers);
		} catch (Exception e) {
			Init.LOGGER.error("RenderCRTExitSign: render failed at {}", entity.getPos(), e);
		}
	}

	private void renderInner(BlockCRTExitSign.BlockEntity entity, MatrixStack matrices, VertexConsumerProvider vertexConsumers) {
		final World world = entity.getWorld();
		if (world == null) {
			return;
		}
		final BlockPos pos = entity.getPos();
		final BlockState state = world.getBlockState(pos);
		if (!(state.getBlock() instanceof BlockCRTExitSign)) {
			return;
		}
		// 整块牌只在最下层绘制一次，middle_down / middle_top / top 的方块实体直接跳过
		if (state.get(BlockCRTExitSign.PART) != BlockCRTExitSign.Part.BOTTOM) {
			return;
		}

		final Direction facing = state.get(BlockCRTExitSign.FACING);
		final BlockCRTExitSign.Arrow arrow = entity.getArrow();
		final boolean flip = entity.isFlipped();

		// 出口名 → 目的地列表：车站按方块坐标就近查找（缓存 2 秒），出口被删时目的地为空
		final Station station = ClientPacketHelper.findStationForSelectionCached(pos);
		final List<MtrData.StationExit> stationExits = MtrData.stationExits(station);
		final List<String> exitNames = entity.getExitNames();
		final List<ExitSignRenderer.Section> sections = new ArrayList<>(exitNames.size());
		for (final String exitName : exitNames) {
			List<String> destinations = null;
			for (final MtrData.StationExit stationExit : stationExits) {
				if (exitName.equals(stationExit.name())) {
					destinations = stationExit.destinations();
					break;
				}
			}
			sections.add(new ExitSignRenderer.Section(exitName,
					destinations == null ? Collections.emptyList() : destinations));
		}

		final Identifier textureId = CustomFontTextureCache.instance.getExitSignTexture(arrow, flip, sections);
		final VertexConsumer vertexConsumer = vertexConsumers.getBuffer(CrtRenderLayers.emissive(textureId));

		matrices.push();
		// BlockEntityRenderDispatcher 已将矩阵平移到方块原点，只用相对坐标，切勿再加 pos
		matrices.translate(0.5F, PANEL_CENTER_Y, 0.5F);
		matrices.multiply(new Quaternionf().rotationY(MathHelper.RADIANS_PER_DEGREE * -facing.asRotation()));
		matrices.multiply(new Quaternionf().rotationZ(MathHelper.RADIANS_PER_DEGREE * 180.0F));
		matrices.translate(0.0F, 0.0F, Z_FACE);
		IDrawing.drawTexture(matrices, vertexConsumer,
				-PANEL_WIDTH / 2.0F, -PANEL_HEIGHT / 2.0F, PANEL_WIDTH, PANEL_HEIGHT,
				0.0F, 0.0F, 1.0F, 1.0F, facing, 0xFFFFFFFF, MAX_LIGHT);
		matrices.pop();
	}

	@Override
	public boolean rendersOutsideBoundingBox(BlockCRTExitSign.BlockEntity entity) {
		return true;
	}
}
