package com.Nanbin.client.Render;

import com.Nanbin.Init;
import com.Nanbin.Registry.RegBlock.BlockCRTRailwaySignWall1;
import com.Nanbin.client.Drawing.CustomFontTextureCache;
import com.Nanbin.mapping.DirectionHelper;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.mtr.block.IBlock;
import org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import org.mtr.tool.Drawing;

import java.util.List;

/**
 * 墙挂铁路指示牌渲染器。
 *
 * <p>几何：每块两格（格宽 0.5），内容高 0.5；整条牌只由左端方块的实体绘制。
 * 绘制复用 {@link RenderCRTRailwaySign#drawSignRow}（与铁路指示牌同一套格子绘制逻辑，
 * 含 MTR 的四类动态标志、CRT 贴图与本项目字体）。</p>
 */
public class RenderCRTRailwaySignWall1<T extends BlockCRTRailwaySignWall1.BlockEntity> implements BlockEntityRenderer<T> {

	/** 单格边长（0.5 格 = 半块），与 MTR 告示牌一致。 */
	protected static final float CELL_SIZE = 0.5F;
	private static final int CELLS_PER_BLOCK = BlockCRTRailwaySignWall1.CELLS_PER_BLOCK;
	private static final long REFRESH_INTERVAL_MS = 1000L;
	private long lastRefreshTime = 0L;

	public RenderCRTRailwaySignWall1(BlockEntityRendererFactory.Context context) {
	}

	@Override
	public boolean rendersOutsideBoundingBox(T entity) {
		return true;
	}

	@Override
	public void render(T entity, float tickDelta, MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, int overlay) {
		final long now = System.currentTimeMillis();
		if (now - lastRefreshTime >= REFRESH_INTERVAL_MS) {
			lastRefreshTime = now;
			CustomFontTextureCache.instance.clearFittedTextureCache();
		}

		final World world = entity.getWorld();
		if (world == null) {
			return;
		}
		final BlockPos pos = entity.getPos();
		final BlockState state = world.getBlockState(pos);
		if (!BlockCRTRailwaySignWall1.isWallSign(state)) {
			return;
		}
		// 整条牌只由左端方块绘制
		if (IBlock.getStatePropertySafe(state, BlockCRTRailwaySignWall1.LEFT)) {
			return;
		}

		final Direction facing = IBlock.getStatePropertySafe(state, Properties.HORIZONTAL_FACING);
		final List<BlockPos> run = BlockCRTRailwaySignWall1.collectRun(world, pos);
		if (run.isEmpty()) {
			return;
		}

		final int cellCount = run.size() * CELLS_PER_BLOCK;
		final String[] signIds = new String[cellCount];
		boolean allEmpty = true;
		for (int i = 0; i < cellCount; i++) {
			final BlockCRTRailwaySignWall1.BlockEntity cellEntity = BlockCRTRailwaySignWall1.getBlockEntity(world, run.get(i / CELLS_PER_BLOCK));
			if (cellEntity != null) {
				signIds[i] = cellEntity.getSignId(i % CELLS_PER_BLOCK);
				if (signIds[i] != null && !signIds[i].isEmpty()) {
					allEmpty = false;
				}
			}
		}
		// 自由布局优先：编辑器保存过 crt_sign_layout 时整条牌按布局渲染
		final com.Nanbin.signage.crt.CRTSignLayout layout =
				com.Nanbin.signage.crt.CRTSignLayout.fromJson(entity.getSignLayout());
		if (layout != null && !layout.isBlank()) {
			// 方块角原点（vanilla BER 矩阵）：抬到面板上沿 y=0.75，转到朝向，再把内容原点移到左缘
			matrices.push();
			matrices.translate(0.5D, 0.75D, 0.5D);
			Drawing.rotateYDegrees(matrices, -DirectionHelper.asRotation(facing));
			Drawing.rotateZDegrees(matrices, 180);
			matrices.translate(-0.5D, 0.0D, 0.36875D);
			try {
				CRTSignLayoutRenderer.render(matrices, vertexConsumers, cellCount * CELL_SIZE, CELL_SIZE,
						layout, facing, cellCount, pos, light);
			} catch (Exception e) {
				Init.LOGGER.error("[RenderCRTRailwaySignWall1] 布局绘制失败 at {}", pos.toShortString(), e);
			}
			matrices.pop();
			return;
		}

		if (allEmpty) {
			return;
		}

		// 整条牌共用的数据选择与线路编号都取左端方块实体
		final LongAVLTreeSet selectedIds = entity.getSelectedIds();
		final LongAVLTreeSet[] cellSelected = new LongAVLTreeSet[cellCount];
		for (int i = 0; i < cellCount; i++) {
			cellSelected[i] = selectedIds;
		}
		final String[] routeNumbers = entity.getRouteNumbers();

		matrices.push();
		// 与布局分支同一套牌面平面：方块角原点 + 模型面板几何（y 4..12、z 2 的正面）
		matrices.translate(0.5D, 0.75D, 0.5D);
		Drawing.rotateYDegrees(matrices, -DirectionHelper.asRotation(facing));
		Drawing.rotateZDegrees(matrices, 180);
		matrices.translate(-0.5D, 0.0D, 0.36875D);
		try {
			RenderCRTRailwaySign.drawSignRow(matrices, vertexConsumers, SignDrawing.immediate(matrices, vertexConsumers),
					pos, signIds, cellSelected, routeNumbers, CELL_SIZE, false, false);
		} catch (Exception e) {
			Init.LOGGER.error("[RenderCRTRailwaySignWall1] 绘制失败 at {}", pos.toShortString(), e);
		}
		matrices.pop();
	}
}
