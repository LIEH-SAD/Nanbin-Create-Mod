package com.Nanbin.client.Render;

import com.Nanbin.Registry.RegBlock.BlockCRTPSDTop1;
import com.Nanbin.client.Drawing.CustomFontTextureCache;
import com.Nanbin.client.Drawing.CustomFontTextureCache.FontType;
import com.Nanbin.client.Drawing.LineMapData;
import com.Nanbin.client.Drawing.LineMapDataResolver;
import com.Nanbin.client.RouteMap.RouteMapGenerator;
import com.Nanbin.client.RouteMap.RouteMapGenerator.PSDStationData;
import com.Nanbin.mapping.DirectionHelper;
import net.minecraft.block.BlockState;
import net.minecraft.client.network.ClientPlayerEntity;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.mtr.MTRClient;
import org.mtr.block.BlockPSDAPGDoorBase;
import org.mtr.block.BlockPSDTop;
import org.mtr.block.IBlock;
import org.mtr.render.BlockEntityRendererExtension;
import org.mtr.render.MainRenderer;
import org.mtr.render.QueuedRenderLayer;
import org.mtr.render.RenderRouteBase;
import org.mtr.render.StoredMatrixTransformations;
import org.mtr.tool.Drawing;

/**
 * CRT 第一代高屏蔽门吊板（CRT_PSD_TOP_1）的内容渲染器。
 * <p>
 * 与 4.0 的 {@code RenderCRTPSDTop1} 行为一致：
 * <ul>
 *     <li>站台查找：先 {@code pos.down(3)} 半径 5，失败再 {@code pos.down(2)} 半径 16；</li>
 *     <li>下方是端玻璃（端玻璃）或吊板被刷成 PERSISTENT=BLANK 时不画；</li>
 *     <li>下方是屏蔽门（{@link BlockPSDAPGDoorBase}）→ 画门牌（PSD 站牌），否则画吊板线路图；</li>
 *     <li>用下方方块的分组属性沿朝向两侧扫描，得出「本格下标 / 组内格数」，按格切 UV；</li>
 *     <li>{@code ARROW_DIRECTION} 奇偶决定整张图是否镜像（reverse），
 *     {@code PERSISTENT} 决定内容区上下边界（NONE 与其它两种高度不同）。</li>
 * </ul>
 * <p>
 * 4.1 适配：{@code BlockEntityRenderer}（4.0 映射层）→ {@link BlockEntityRendererExtension}；
 * render 签名换成 {@code (T, MatrixStack, VertexConsumerProvider, ClientWorld, ClientPlayerEntity, float, int, int)}；
 * {@code GraphicsHolder} 的 rotate/translate/pop → {@code MatrixStack} + {@link Drawing}；
 * {@code entity.getWorld2()/getPos2()} → 原版 {@code getWorld()/getPos()}；
 * {@code InitClient.findClosePlatform} → {@link MTRClient#findClosePlatform}。
 */
public class RenderCRTPSDTop1 extends BlockEntityRendererExtension<BlockCRTPSDTop1.BlockEntity> implements IBlock {

	private static final float Z_FACE = 1.95F / 16F;
	private static final float CONTENT_BOTTOM = 0.4375F;
	private static final float CONTENT_TOP = CONTENT_BOTTOM - 0.6F;
	private static final float PERSISTENT_BOTTOM = (CONTENT_TOP + CONTENT_BOTTOM) / 2F;
	private static final int PLATFORM_SEARCH_Y_OFFSET = 3;
	private static final int PLATFORM_SEARCH_DISTANCE = 5;
	private static final int VERTICAL_OFFSET_TO_PSD = 2;
	private static final int PLATFORM_SEARCH_FALLBACK_DISTANCE = 16;

	/** 门牌：阿里普惠体中文 + Source Sans 3 数字/拉丁。 */
	private static final FontType SIGN_FONT_TYPE = FontType.ALIBABA;
	private static final FontType SIGN_CIRCLE_FONT_TYPE = FontType.SOURCE_SANS_3;
	private static final int SIGN_STATION_FONT_SIZE = 105;
	private static final int SIGN_SIDE_FONT_SIZE = 70;
	private static final int SIGN_BADGE_FONT_SIZE = 46;
	private static final float SIGN_LATIN_FONT_RATIO = 0.58F;
	private static final float SIGN_GAP_RATIO = 0.05F;
	private static final int SIGN_TEXT_COLOR = 0xFF000000;

	/** 线路图：思源黑体常规中文 + Source Sans 3 数字/拉丁。 */
	private static final FontType MAP_NAME_FONT_TYPE = FontType.SOURCE_HAN_REGULAR;
	private static final FontType MAP_NUMBER_FONT_TYPE = FontType.SOURCE_SANS_REGULAR;
	private static final int MAP_NAME_FONT_SIZE = 114;
	private static final int MAP_NUMBER_FONT_SIZE = 60;
	private static final float MAP_LATIN_FONT_RATIO = 13F / 24F;
	private static final float MAP_GAP_RATIO = 0.45F;
	private static final int MAP_TEXT_COLOR = 0xFF111111;

	public RenderCRTPSDTop1(BlockEntityRendererFactory.Context context) {
	}

	@Override
	public void render(BlockCRTPSDTop1.BlockEntity entity, MatrixStack matrixStack, VertexConsumerProvider vertexConsumerProvider, ClientWorld clientWorld, ClientPlayerEntity clientPlayerEntity, float tickDelta, int light, int overlay) {
		final BlockPos pos = entity.getPos();
		final BlockState state = clientWorld.getBlockState(pos);
		if (!(state.getBlock() instanceof BlockCRTPSDTop1)) {
			return;
		}

		final Direction facing = IBlock.getStatePropertySafe(state, DirectionHelper.FACING);
		final BlockPSDTop.EnumPersistent persistent = IBlock.getStatePropertySafe(state, BlockPSDTop.PERSISTENT);
		final boolean reverse = IBlock.getStatePropertySafe(state, BlockPSDTop.ARROW_DIRECTION) % 2 != 0;

		final long[] platformId = {0};
		MTRClient.findClosePlatform(pos.down(PLATFORM_SEARCH_Y_OFFSET), PLATFORM_SEARCH_DISTANCE, platform -> platformId[0] = platform.getId());
		if (platformId[0] == 0) {
			MTRClient.findClosePlatform(pos.down(VERTICAL_OFFSET_TO_PSD), PLATFORM_SEARCH_FALLBACK_DISTANCE, platform -> platformId[0] = platform.getId());
		}
		if (platformId[0] == 0) {
			return;
		}

		final int kind = BlockCRTPSDTop1.getContentKind(state, clientWorld.getBlockState(pos.down()));
		final boolean door = kind == BlockCRTPSDTop1.CUT_DOOR;
		if (kind == BlockCRTPSDTop1.CUT_NONE || kind == BlockCRTPSDTop1.CUT_GLASS_END) {
			return;
		}
		if (persistent == BlockPSDTop.EnumPersistent.BLANK) {
			// 刷子把吊板切成 blank 时不显示内容（与 MTR 相同）
			return;
		}

		final Group group = findGroup(clientWorld, pos, facing, kind);
		final boolean persistentNone = persistent == BlockPSDTop.EnumPersistent.NONE;
		final float contentBottom = persistentNone ? CONTENT_BOTTOM : PERSISTENT_BOTTOM;
		final float bandHeight = contentBottom - CONTENT_TOP;
		// 本组总宽度（格）：门一组 2 格、玻璃刷成几格就是几格。站牌／线路图都按整组生成再切片。
		final float groupBlocks = group.count();

		final Identifier texture;
		if (door) {
			final PSDStationData data = RouteMapGenerator.resolvePSDStationData(platformId[0]);
			if (data == null || data.stationName().isEmpty()) {
				return;
			}
			texture = CustomFontTextureCache.instance.getPSDStationSignTexture(
					data.stationName(), data.previousStationName(), data.nextStationName(), data.routeNumber(), data.stationNumber(),
					data.lineColor(), SIGN_TEXT_COLOR, groupBlocks, bandHeight,
					SIGN_FONT_TYPE, SIGN_CIRCLE_FONT_TYPE, SIGN_STATION_FONT_SIZE, SIGN_SIDE_FONT_SIZE, SIGN_BADGE_FONT_SIZE,
					SIGN_LATIN_FONT_RATIO, SIGN_GAP_RATIO, reverse
			);
		} else {
			final LineMapData data = LineMapDataResolver.resolve(platformId[0]);
			if (data == null || data.stations().isEmpty()) {
				return;
			}
			texture = CustomFontTextureCache.instance.getFasciaLineMapTexture(data, group.count(), bandHeight,
					MAP_NAME_FONT_TYPE, MAP_NUMBER_FONT_TYPE, MAP_NAME_FONT_SIZE, MAP_NUMBER_FONT_SIZE,
					MAP_LATIN_FONT_RATIO, MAP_GAP_RATIO, MAP_TEXT_COLOR, reverse);
		}

		final int shadingColor = RenderRouteBase.getShadingColor(facing, 0xFFFFFFFF);
		// 按「本格下标 i / 组内总格数 N」切纹理：一扇门（2 格）上方的两块吊板各画一半，
		// 合起来才是横跨整扇门的大站牌。
		final float u1 = (float) group.index() / group.count();
		final float u2 = (float) (group.index() + 1) / group.count();

		final StoredMatrixTransformations matrix = new StoredMatrixTransformations(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
		matrix.add(matrices -> {
			Drawing.rotateYDegrees(matrices, -DirectionHelper.asRotation(facing));
			Drawing.rotateZDegrees(matrices, 180);
			matrices.translate(0, 0, Z_FACE);
		});

		MainRenderer.scheduleRender(texture, false, QueuedRenderLayer.EXTERIOR, (matrices, vertexConsumer, offset) -> {
			matrix.transform(matrices, offset);
			new Drawing(matrices, vertexConsumer)
					.setVerticesWH(-0.5F, CONTENT_TOP, 1F, bandHeight)
					.setUv(u1, 0F, u2, 1F)
					.setColor(shadingColor)
					.setLight(light)
					.draw();
			matrices.pop();
		});
	}

	/** 吊板分组：本格在组内的下标（从乘客左手边数起，0 起）与组内总格数。 */
	private static final class Group {

		private final int index;
		private final int count;

		private Group(int index, int count) {
			this.index = index;
			this.count = count;
		}

		private int index() {
			return index;
		}

		private int count() {
			return count;
		}
	}

	/**
	 * 扫描本行吊板得到分组。分组以下方门／玻璃的分组属性为准（乘客视角最左端 LEFT、中间 MIDDLE、最右端 RIGHT，
	 * 与 MTR 的刷子分组一致），吊板自身无需同步该属性。
	 */
	private static Group findGroup(ClientWorld world, BlockPos pos, Direction facing, int kind) {
		final int left = countTowards(world, pos, facing.rotateYCounterclockwise(), kind, EnumSide.LEFT);
		final int right = countTowards(world, pos, facing.rotateYClockwise(), kind, EnumSide.RIGHT);
		return new Group(left, left + 1 + right);
	}

	/**
	 * 从 pos 出发沿 direction 数出本组的格数：遇到 MIDDLE 计入并继续，遇到 endSide（分组端点）计入并停止，
	 * 其它情况（非同类吊板、非同类下方方块、另一分组端点）立即停止。
	 */
	private static int countTowards(ClientWorld world, BlockPos pos, Direction direction, int kind, EnumSide endSide) {
		int count = 0;
		BlockPos current = pos.offset(direction);
		while (world.getBlockState(current).getBlock() instanceof BlockCRTPSDTop1) {
			final BlockState below = world.getBlockState(current.down());
			// 与 4.0 一样只认同一类下方方块（门 1/门 2、玻璃与端玻璃之间不连着算一组）
			final BlockState top = world.getBlockState(current);
			if (BlockCRTPSDTop1.getContentKind(top, below) != kind) {
				break;
			}
			final EnumSide side = BlockCRTPSDTop1.getCutKind(top) == BlockCRTPSDTop1.CUT_NONE
					? sideOf(below) : IBlock.getStatePropertySafe(top, IBlock.SIDE_EXTENDED);
			if (side == EnumSide.MIDDLE) {
				count++;
			} else {
				if (side == endSide) {
					count++;
				}
				break;
			}
			current = current.offset(direction);
		}
		return count;
	}

	/** 取分组属性：门用 SIDE，玻璃／端玻璃用 SIDE_EXTENDED。 */
	private static EnumSide sideOf(BlockState state) {
		return state.getBlock() instanceof BlockPSDAPGDoorBase
				? IBlock.getStatePropertySafe(state, IBlock.SIDE)
				: IBlock.getStatePropertySafe(state, IBlock.SIDE_EXTENDED);
	}
}
