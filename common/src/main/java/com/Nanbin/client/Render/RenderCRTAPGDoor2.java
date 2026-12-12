package com.Nanbin.client.Render;

import com.Nanbin.Init;
import com.Nanbin.Registry.RegBlock.BlockCRTAPGDoor2;
import com.Nanbin.Registry.RegBlock.BlockCRTAPGGlass2;
import com.Nanbin.Registry.RegBlock.BlockCRTAPGGlassEnd2;
import com.Nanbin.Registry.RegBlock.BlockCRTPlatform;
import mtr.MTRClient;
import mtr.block.BlockAPGGlass;
import mtr.block.BlockAPGGlassEnd;
import mtr.block.BlockPSDAPGDoorBase;
import mtr.block.IBlock;
import mtr.client.ClientData;
import mtr.data.Platform;
import mtr.data.ScheduleEntry;
import mtr.mappings.ModelDataWrapper;
import mtr.mappings.ModelMapper;
import mtr.mappings.UtilitiesClient;
import mtr.render.MoreRenderLayers;
import mtr.render.StoredMatrixTransformations;
import net.minecraft.block.Block;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.client.model.Model;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

import java.util.Set;
import java.util.function.Consumer;

/**
 * CRT 第二代矮屏蔽门渲染器：绘制门页（随开合平移）、门顶指示灯与站台面地灯（站台为 CRT 站台时）。
 *
 * <p>指示灯状态与 MTR 自身的屏蔽门（{@code RenderPSDAPGDoor#isDoorLightOn}）同一套语义：
 * 按方块实体的<b>目标开合度</b> {@code getOpenValue()}（0..32）判断，而不是门页的客户端插值
 * {@code getOpen()}——插值只在方块被渲染时推进，被视锥剔除后不会前进，用它判断会出现
 * 「门已经完全打开、指示灯仍在闪烁」。0 = 灭灯，32 = 常亮，中间值按 0.5 秒节拍闪烁。</p>
 */
public class RenderCRTAPGDoor2 implements BlockEntityRenderer<BlockCRTAPGDoor2.BlockEntity> {

	private static final ModelSingleCube CRT_APG_TOP_2 = new ModelSingleCube(34, 9, 0, 8, 1, 16, 8, 1);
	private static final ModelAPGDoorBottom CRT_APG_BOTTOM_2 = new ModelAPGDoorBottom();
	private static final ModelAPGDoorLight CRT_APG_LIGHT_2 = new ModelAPGDoorLight();
	private static final ModelAPGDoorGround CRT_APG_GROUND_LIGHT_2 = new ModelAPGDoorGround();
	private static final ModelSingleCube CRT_APG_DOOR_LOCKED_2 = new ModelSingleCube(6, 6, 5, 10, 1, 6, 6, 0);

	private static final double ARRIVAL_WARNING_BLINK_PERIOD = 40.0;
	private static final long ARRIVAL_WARNING_TIME_MS = 60000;
	private static final int PLATFORM_SEARCH_RANGE = 3;

	/**
	 * 门「完全打开」的目标开合度上限：{@code TileEntityPSDAPGDoorBase} 的 open 值域是 0..32，
	 * 与 MTR 自身屏蔽门 {@code RenderPSDAPGDoor#isDoorLightOn} 的判定一致。
	 */
	private static final int OPEN_VALUE_MAX = 32;

	public RenderCRTAPGDoor2(BlockEntityRendererFactory.Context context) {
	}

	@Override
	public void render(BlockCRTAPGDoor2.BlockEntity entity, float tickDelta, MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, int overlay) {
		final World world = entity.getWorld();
		if (world == null) {
			return;
		}
		final BlockPos blockPos = entity.getPos();
		if (!(world.getBlockState(blockPos).getBlock() instanceof BlockCRTAPGDoor2)) {
			return;
		}

		final Direction facing = IBlock.getStatePropertySafe(world, blockPos, BlockPSDAPGDoorBase.FACING);
		final boolean side = IBlock.getStatePropertySafe(world, blockPos, BlockPSDAPGDoorBase.SIDE) == IBlock.EnumSide.RIGHT;
		final boolean half = IBlock.getStatePropertySafe(world, blockPos, BlockPSDAPGDoorBase.HALF) == DoubleBlockHalf.UPPER;
		final boolean unlocked = IBlock.getStatePropertySafe(world, blockPos, BlockPSDAPGDoorBase.UNLOCKED);
		final int openValue = entity.getOpenValue();
		final double open = Math.min(entity.getOpen(MTRClient.getLastFrameDuration()), 1.0);

		final StoredMatrixTransformations baseMatrix = translateToBlock(facing, true);
		final StoredMatrixTransformations groundMatrix = translateToBlock(facing, false);

		final boolean isTrainApproaching = isTrainApproaching(blockPos);
		// 指示灯状态按「目标开合度」判断，与 MTR 自身屏蔽门（RenderPSDAPGDoor#isDoorLightOn）一致。
		// 不能用门页的客户端插值 getOpen()：插值只在方块被渲染时推进，方块被视锥剔除或
		// 玩家移开视角后插值会停住，门已经完全打开时指示灯还在闪。
		final boolean isDoorFullyOpen = openValue >= OPEN_VALUE_MAX;
		final boolean isDoorMoving = openValue > 0 && openValue < OPEN_VALUE_MAX;
		final long gameTime = world.getTime();
		final boolean isArrivalBlinkOn = gameTime % (long) ARRIVAL_WARNING_BLINK_PERIOD < ARRIVAL_WARNING_BLINK_PERIOD / 2.0;

		// 门顶指示灯：贴在门页上方的玻璃旁（穷举实例，两个 MTR 原生门也一并识别）
		if (half) {
			final Block neighbour = world.getBlockState(blockPos.offset(side ? facing.rotateYClockwise() : facing.rotateYCounterclockwise())).getBlock();
			if (neighbour instanceof BlockCRTAPGGlass2 || neighbour instanceof BlockCRTAPGGlassEnd2 || neighbour instanceof BlockAPGGlass || neighbour instanceof BlockAPGGlassEnd) {
				final String lightTexture;
				final boolean lightOn;
				if (isDoorFullyOpen) {
					lightTexture = "green";
					lightOn = true;
				} else if (isDoorMoving) {
					lightOn = isBlinkOn();
					lightTexture = lightOn ? "green" : "off";
				} else if (isTrainApproaching) {
					lightOn = isArrivalBlinkOn;
					lightTexture = lightOn ? "yellow" : "off";
				} else {
					lightTexture = "off";
					lightOn = false;
				}
				// 亮灯走 MTR 的 LIGHT 层、灭灯走 EXTERIOR 层（与 RenderPSDAPGDoor 相同）。
				drawModel(matrices, vertexConsumers, baseMatrix, blockTexture("crt_apg_door_light_" + lightTexture + ".png"), CRT_APG_LIGHT_2, lightOn, light, overlay, graphics -> {
					graphics.translate(side ? -0.5F : 0.5F, 0.0F, 0.0F);
					graphics.scale(0.5F, 1.0F, 1.0F);
				});
			}
		}

		// 站台面地灯：仅当门下方为 CRT 站台方块时绘制（左右两侧用不同贴图避免镜像问题）
		if (!half) {
			final Block blockBelow = world.getBlockState(blockPos.down()).getBlock();
			if (blockBelow instanceof BlockCRTPlatform) {
				final String groundTexture = side ? "crt_ground_light_off.png" : "crt_ground_light_off_flipped.png";
				drawModel(matrices, vertexConsumers, groundMatrix, blockTexture(groundTexture), CRT_APG_GROUND_LIGHT_2, false, light, overlay, null);
			}
		}

		// 门页：随开合度沿门框方向平移
		final StoredMatrixTransformations doorMatrix = baseMatrix.copy();
		doorMatrix.add(graphics -> graphics.translate(open * (side ? -1 : 1), 0.0, 0.0));

		drawModel(matrices, vertexConsumers, doorMatrix, blockTexture("crt_apg_door_2_" + (half ? "top" : "bottom") + "_" + (side ? "right" : "left") + ".png"), half ? CRT_APG_TOP_2 : CRT_APG_BOTTOM_2, false, light, overlay, null);

		if (half && !unlocked) {
			drawModel(matrices, vertexConsumers, doorMatrix, new Identifier("mtr", "textures/block/sign/door_not_in_use.png"), CRT_APG_DOOR_LOCKED_2, false, light, overlay, null);
		}
	}

	@Override
	public boolean rendersOutsideBoundingBox(BlockCRTAPGDoor2.BlockEntity entity) {
		return true;
	}

	private static StoredMatrixTransformations translateToBlock(Direction facing, boolean flipVertical) {
		final StoredMatrixTransformations matrix = new StoredMatrixTransformations();
		matrix.add(graphics -> {
			// vanilla 的 BlockEntityRenderDispatcher 已将 matrices 平移到本方块坐标原点，因此用相对坐标
			graphics.translate(0.5, 0.0, 0.5);
			UtilitiesClient.rotateYDegrees(graphics, -facing.asRotation());
			if (flipVertical) {
				UtilitiesClient.rotateXDegrees(graphics, 180.0F);
			}
		});
		return matrix;
	}

	private static void drawModel(MatrixStack matrices, VertexConsumerProvider vertexConsumers, StoredMatrixTransformations matrix, Identifier texture, Model model, boolean translucent, int light, int overlay, Consumer<MatrixStack> decoration) {
		matrix.transform(matrices);
		if (decoration != null) {
			decoration.accept(matrices);
		}
		final RenderLayer renderLayer = translucent ? MoreRenderLayers.getLight(texture, true) : MoreRenderLayers.getExterior(texture);
		model.render(matrices, vertexConsumers.getBuffer(renderLayer), light, overlay, 1.0F, 1.0F, 1.0F, 1.0F);
		matrices.pop();
	}

	private static Identifier blockTexture(String fileName) {
		return new Identifier(Init.MOD_ID, "textures/block/" + fileName);
	}

	/** 门体运动中指示灯的闪烁节拍：与 MTR 自身屏蔽门一致（0.5 秒亮 / 0.5 秒灭）。 */
	private static boolean isBlinkOn() {
		return System.currentTimeMillis() / 500L % 2L == 0;
	}

	/** 判断门口附近是否有列车即将到站（用于指示灯闪烁提示）。 */
	private boolean isTrainApproaching(BlockPos doorPos) {
		try {
			final long now = System.currentTimeMillis();
			long earliestArrival = Long.MAX_VALUE;
			for (final Platform platform : ClientData.PLATFORMS) {
				if (isNearPlatform(doorPos, platform)) {
					final Set<ScheduleEntry> entries = ClientData.SCHEDULES_FOR_PLATFORM.get(platform.id);
					if (entries != null) {
						for (final ScheduleEntry entry : entries) {
							final long timeUntilArrival = entry.arrivalMillis - now;
							if (timeUntilArrival > 0 && timeUntilArrival < earliestArrival) {
								earliestArrival = timeUntilArrival;
							}
						}
					}
				}
			}
			return earliestArrival <= ARRIVAL_WARNING_TIME_MS;
		} catch (Exception e) {
			Init.LOGGER.error("[CRTAPGDoor2] isTrainApproaching error", e);
		}
		return false;
	}

	/** 判断门是否位于站台沿线（按站台两端坐标的 XZ 包围盒判定，含 PLATFORM_SEARCH_RANGE 裕量）。 */
	private static boolean isNearPlatform(BlockPos doorPos, Platform platform) {
		final BlockPos position1 = platform.getMidPos();
		if (position1 == null) {
			return false;
		}
		final BlockPos position2 = platform.getOtherPosition(position1);
		if (position2 == null) {
			return false;
		}
		return doorPos.getX() >= Math.min(position1.getX(), position2.getX()) - PLATFORM_SEARCH_RANGE
				&& doorPos.getX() <= Math.max(position1.getX(), position2.getX()) + PLATFORM_SEARCH_RANGE
				&& doorPos.getZ() >= Math.min(position1.getZ(), position2.getZ()) - PLATFORM_SEARCH_RANGE
				&& doorPos.getZ() <= Math.max(position1.getZ(), position2.getZ()) + PLATFORM_SEARCH_RANGE;
	}

	/** 门顶指示灯：门框上方的小灯条（含可旋转的遮光片）。 */
	private static class ModelAPGDoorLight extends Model {
		private final ModelMapper bone;

		private ModelAPGDoorLight() {
			super(RenderLayer::getEntityCutout);
			final ModelDataWrapper modelDataWrapper = new ModelDataWrapper(this, 8, 8);
			bone = new ModelMapper(modelDataWrapper);
			bone.texOffs(0, 4).addBox(-0.5F, -9.0F, -7.0F, 1, 1, 3, 0.05F, false);
			final ModelMapper cube = new ModelMapper(modelDataWrapper);
			cube.setPos(0.0F, -9.05F, -4.95F);
			bone.addChild(cube);
			cube.setRotationAngle(0.3927F, 0.0F, 0.0F);
			cube.texOffs(0, 0).addBox(-0.5F, 0.05F, -3.05F, 1, 1, 3, 0.05F, false);
			modelDataWrapper.setModelPart(8, 8);
			bone.setModelPart();
		}

		@Override
		public void render(MatrixStack matrices, net.minecraft.client.render.VertexConsumer vertices, int light, int overlay, float red, float green, float blue, float alpha) {
			bone.render(matrices, vertices, 0.0F, 0.0F, 0.0F, light, overlay);
		}
	}

	/** 站台面地灯：贴地的方形光带（第二代不闪烁）。 */
	private static class ModelAPGDoorGround extends Model {
		private final ModelMapper bone;

		private ModelAPGDoorGround() {
			super(RenderLayer::getEntityCutout);
			final ModelDataWrapper modelDataWrapper = new ModelDataWrapper(this, 16, 16);
			bone = new ModelMapper(modelDataWrapper);
			bone.texOffs(0, 0).addBox(-8.0F, 0.0F, -8.0F, 16, 0, 16, 0.0F, false);
			modelDataWrapper.setModelPart(16, 16);
			bone.setModelPart();
		}

		@Override
		public void render(MatrixStack matrices, net.minecraft.client.render.VertexConsumer vertices, int light, int overlay, float red, float green, float blue, float alpha) {
			bone.render(matrices, vertices, 0.0F, 0.0F, 0.0F, light, overlay);
		}
	}

	/** 门页：底下一段门板 + 顶部斜面板。 */
	private static class ModelAPGDoorBottom extends Model {
		private final ModelMapper bone;

		private ModelAPGDoorBottom() {
			super(RenderLayer::getEntityCutout);
			final ModelDataWrapper modelDataWrapper = new ModelDataWrapper(this, 34, 27);
			bone = new ModelMapper(modelDataWrapper);
			bone.texOffs(0, 0).addBox(-8.0F, -16.0F, -7.0F, 16, 16, 1, 0.0F, false);
			bone.texOffs(0, 17).addBox(-8.0F, -6.0F, -8.0F, 16, 6, 1, 0.0F, false);
			final ModelMapper cube = new ModelMapper(modelDataWrapper);
			cube.setPos(0.0F, -6.0F, -8.0F);
			bone.addChild(cube);
			cube.setRotationAngle(-0.7854F, 0.0F, 0.0F);
			cube.texOffs(0, 24).addBox(-8.0F, -2.0F, 0.0F, 16, 2, 1, 0.0F, false);
			modelDataWrapper.setModelPart(34, 27);
			bone.setModelPart();
		}

		@Override
		public void render(MatrixStack matrices, net.minecraft.client.render.VertexConsumer vertices, int light, int overlay, float red, float green, float blue, float alpha) {
			bone.render(matrices, vertices, 0.0F, 0.0F, 0.0F, light, overlay);
		}
	}

	/** 单个方块大小的立方体模型（门页上半部 / 「此门停用」提示牌）。 */
	private static class ModelSingleCube extends Model {
		private final ModelMapper cube;

		private ModelSingleCube(int textureWidth, int textureHeight, int x, int y, int z, int length, int height, int depth) {
			super(RenderLayer::getEntityCutout);
			final ModelDataWrapper modelDataWrapper = new ModelDataWrapper(this, textureWidth, textureHeight);
			cube = new ModelMapper(modelDataWrapper);
			cube.texOffs(0, 0).addBox(x - 8.0F, y - 16.0F, z - 8.0F, length, height, depth, 0.0F, false);
			modelDataWrapper.setModelPart(textureWidth, textureHeight);
			cube.setModelPart();
		}

		@Override
		public void render(MatrixStack matrices, net.minecraft.client.render.VertexConsumer vertices, int light, int overlay, float red, float green, float blue, float alpha) {
			cube.render(matrices, vertices, 0.0F, 0.0F, 0.0F, light, overlay);
		}
	}
}
