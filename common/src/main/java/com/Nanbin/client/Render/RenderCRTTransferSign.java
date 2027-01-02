package com.Nanbin.client.Render;

import com.Nanbin.Init;
import com.Nanbin.Registry.RegBlock.BlockCRTTransferSign;
import com.Nanbin.Registry.RegBlock.BlockCRTTransferSign.BlockEntity.TransferLine;
import com.Nanbin.client.Drawing.CrtRenderLayers;
import com.Nanbin.client.Drawing.CustomFontTextureCache;
import com.Nanbin.client.Drawing.TransferSignRenderer;
import mtr.client.IDrawing;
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

import java.util.List;

/**
 * CRT 换乘指示贴纸（贴地）渲染器。
 *
 * <p>贴图与四边形都严格按 2250×1050 mm = {@code 2.25×1.05} 格（{@link TransferSignRenderer#STICKER_ASPECT}）
 * 等比绘制，绝不拉伸；多条线路时每条按 1/N 等比缩放并列排布，各自保持原比例。</p>
 *
 * <p><b>坐标系</b>：方块中心为原点，先把局部 -X 对齐到方块 {@code FACING}（箭头指向），
 * 再叠加用户在配置界面设置的俯视旋转角与 X/Z 位移；Y 固定贴地（+0.012 格防闪烁），
 * 可用 offsetY 微调高度。法线朝 {@link Direction#UP}，俯视可读。</p>
 */
public class RenderCRTTransferSign implements BlockEntityRenderer<BlockCRTTransferSign.BlockEntity> {

	/** 贴纸尺寸（格）：原 1500×700 mm 的 1.5 倍 = 2250×1050 mm，与方块选区形状共用常量。 */
	private static final float STICKER_LONG = BlockCRTTransferSign.STICKER_LONG;
	private static final float STICKER_SHORT = BlockCRTTransferSign.STICKER_SHORT;
	/** 贴地轻微抬高，避免与地板 z-fighting。 */
	private static final float GROUND_EPSILON = 0.012F;
	private static final int MAX_LIGHT = 15728880;

	public RenderCRTTransferSign(BlockEntityRendererFactory.Context context) {
	}

	@Override
	public void render(BlockCRTTransferSign.BlockEntity entity, float tickDelta, MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, int overlay) {
		try {
			renderInner(entity, matrices, vertexConsumers);
		} catch (Exception e) {
			Init.LOGGER.error("RenderCRTTransferSign: render failed at {}", entity.getPos(), e);
		}
	}

	private void renderInner(BlockCRTTransferSign.BlockEntity entity, MatrixStack matrices, VertexConsumerProvider vertexConsumers) {
		final World world = entity.getWorld();
		if (world == null) {
			return;
		}
		final BlockPos pos = entity.getPos();
		final BlockState state = world.getBlockState(pos);
		if (!(state.getBlock() instanceof BlockCRTTransferSign)) {
			return;
		}
		List<TransferLine> lines = entity.getResolvedLines();
		if (lines.isEmpty()) {
			// 尚未选择换乘线路时显示中性灰占位贴纸，避免刚放置的方块看起来像没渲染
			lines = List.of(new TransferLine(0L, 0xFF7A7A7A, "", "换乘", "Transfer"));
		}
		final Direction facing = state.get(BlockCRTTransferSign.FACING);

		matrices.push();
		// BlockEntityRenderDispatcher 已将矩阵平移到方块坐标原点，只用相对偏移，切勿再加 pos
		matrices.translate(0.5F, GROUND_EPSILON + entity.getOffsetY(), 0.5F);
		// -90° 把贴图的 -X（箭头指向）转到方块 FACING 方向
		matrices.multiply(new Quaternionf().rotationY(MathHelper.RADIANS_PER_DEGREE * (-facing.asRotation() - 90F)));
		// 位移：局部 -X 为前方（offsetZ）、-Z 为右方（offsetX）
		matrices.translate(-entity.getOffsetZ(), 0F, -entity.getOffsetX());
		// 用户设置的俯视旋转角（顺时针为正）
		matrices.multiply(new Quaternionf().rotationY(MathHelper.RADIANS_PER_DEGREE * -entity.getRotation()));

		final int count = lines.size();
		final float longSide = STICKER_LONG / count;
		final float shortSide = STICKER_SHORT / count;
		for (int i = 0; i < count; i++) {
			final TransferLine line = lines.get(i);
			final Identifier textureId = CustomFontTextureCache.instance.getTransferSignTexture(
					line.color(), line.number(), line.zhLabel(), line.enLabel());
			final VertexConsumer consumer = vertexConsumers.getBuffer(CrtRenderLayers.emissive(textureId));

			matrices.push();
			// 多条线路沿短边并列居中，每条独立保持 1500:700 比例
			matrices.translate(0F, 0F, (i - (count - 1) / 2F) * shortSide);
			final float x0 = -longSide / 2F;
			final float x1 = longSide / 2F;
			final float z0 = -shortSide / 2F;
			final float z1 = shortSide / 2F;
			// IDrawing.drawTexture 的四个顶点 UV 依次是 (u1,v2),(u2,v2),(u2,v1),(u1,v1)：
			// 要贴图 U 沿长边 X、V 沿短边 Z（不旋转、不镜像），必须按此顶点顺序传入。
			IDrawing.drawTexture(matrices, consumer,
					x0, 0F, z1,
					x1, 0F, z1,
					x1, 0F, z0,
					x0, 0F, z0,
					0F, 0F, 1F, 1F,
					Direction.UP, 0xFFFFFFFF, MAX_LIGHT);
			matrices.pop();
		}
		matrices.pop();
	}

	@Override
	public boolean rendersOutsideBoundingBox(BlockCRTTransferSign.BlockEntity entity) {
		return true;
	}
}
