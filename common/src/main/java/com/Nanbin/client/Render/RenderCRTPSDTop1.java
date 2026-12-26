package com.Nanbin.client.Render;

import com.Nanbin.Registry.RegBlock.BlockCRTPSDTop1;
import com.Nanbin.client.Drawing.CrtRenderLayers;
import com.Nanbin.client.Drawing.CustomFontTextureCache;
import com.Nanbin.client.Drawing.CustomFontTextureCache.FontType;
import com.Nanbin.client.Drawing.LineMapData;
import com.Nanbin.client.Drawing.LineMapDataResolver;
import com.Nanbin.mapping.MtrData;
import mtr.block.BlockPSDAPGDoorBase;
import mtr.block.BlockPSDTop;
import mtr.block.IBlock;
import mtr.client.ClientData;
import mtr.client.IDrawing;
import mtr.data.Station;
import mtr.render.RenderRouteBase;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRenderer;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.joml.Quaternionf;
import net.minecraft.util.math.MathHelper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CRT 第一代高屏蔽门吊板渲染器：吊板本身承载 MTR 标准导视 —— 门上方画站牌
 * （本站 / 上一站 / 下一站 / 线路编号），玻璃上方画整条线路图。
 *
 * <p>MTR 4 → 3.6.3 适配：{@code MainRenderer.scheduleRender} → 直接用 {@link CrtRenderLayers} +
 * {@link IDrawing} 在当前矩阵栈上绘制；{@code InitClient.findClosePlatform} → MTR 3 的
 * {@code BlockPSDTop.TileEntityRouteBase#getPlatformId}；{@code MinecraftClientData.simplifiedRoutes} →
 * {@link ClientData#DATA_CACHE} 的 {@code requestPlatformIdToRoutes}（MTR 3.6.3 无 SimplifiedRoute）。</p>
 */
public class RenderCRTPSDTop1 implements BlockEntityRenderer<BlockCRTPSDTop1.BlockEntity> {

	private static final float Z_FACE = 1.95F / 16F;
	private static final float CONTENT_BOTTOM = 0.4375F;
	private static final float CONTENT_TOP = CONTENT_BOTTOM - 0.6F;
	private static final float PERSISTENT_BOTTOM = (CONTENT_TOP + CONTENT_BOTTOM) / 2F;
	private static final FontType SIGN_FONT_TYPE = FontType.SOURCE_HAN_REGULAR;
	private static final FontType SIGN_CIRCLE_FONT_TYPE = FontType.SOURCE_SANS_SEMIBOLD;
	private static final int SIGN_STATION_FONT_SIZE = 105;
	private static final int SIGN_SIDE_FONT_SIZE = 70;
	private static final int SIGN_BADGE_FONT_SIZE = 46;
	private static final float SIGN_LATIN_FONT_RATIO = 0.58F;
	private static final float SIGN_GAP_RATIO = 0.05F;
	private static final int SIGN_TEXT_COLOR = 0xFF000000;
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
	public void render(BlockCRTPSDTop1.BlockEntity entity, float tickDelta, MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, int overlay) {
		final World world = entity.getWorld();
		if (world == null) {
			return;
		}
		final BlockPos pos = entity.getPos();
		final BlockState state = world.getBlockState(pos);
		final Direction facing = IBlock.getStatePropertySafe(state, net.minecraft.block.HorizontalFacingBlock.FACING);
		final BlockPSDTop.EnumPersistent persistent = IBlock.getStatePropertySafe(state, BlockPSDTop.PERSISTENT);
		final boolean reverse = IBlock.getStatePropertySafe(state, BlockPSDTop.ARROW_DIRECTION) % 2 != 0;
		final long platformId = entity.getPlatformId(ClientData.PLATFORMS, ClientData.DATA_CACHE);
		if (platformId == 0) {
			return;
		}

		final int contentKind = BlockCRTPSDTop1.getContentKind(state, world.getBlockState(pos.down()));
		if (contentKind == BlockCRTPSDTop1.CUT_NONE || contentKind == BlockCRTPSDTop1.CUT_GLASS_END) {
			return;
		}
		final boolean door = contentKind == BlockCRTPSDTop1.CUT_DOOR;
		if (persistent == BlockPSDTop.EnumPersistent.BLANK) {
			// 刷子把吊板切成 blank 时不显示内容（与 MTR 相同）
			return;
		}

		final Group group = findGroup(world, pos, facing, contentKind);
		final boolean persistentNone = persistent == BlockPSDTop.EnumPersistent.NONE;
		final float contentBottom = persistentNone ? CONTENT_BOTTOM : PERSISTENT_BOTTOM;
		final float bandHeight = contentBottom - CONTENT_TOP;

		final Identifier texture;
		if (door) {
			final PSDStationData data = resolvePSDStationData(platformId);
			if (data == null || data.stationName().isEmpty()) {
				return;
			}
			texture = CustomFontTextureCache.instance.getPSDStationSignTexture(
					data.stationName(), data.previousStationName(), data.nextStationName(), data.routeNumber(), data.stationNumber(),
					data.lineColor(), SIGN_TEXT_COLOR, group.count(), bandHeight,
					SIGN_FONT_TYPE, SIGN_CIRCLE_FONT_TYPE, SIGN_STATION_FONT_SIZE, SIGN_SIDE_FONT_SIZE, SIGN_BADGE_FONT_SIZE,
					SIGN_LATIN_FONT_RATIO, SIGN_GAP_RATIO, reverse);
		} else {
			final LineMapData data = LineMapDataResolver.resolve(platformId);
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

		matrices.push();
		// vanilla 的 BlockEntityRenderDispatcher 已将 matrices 平移到本方块坐标原点，因此用相对坐标。
		matrices.translate(0.5, 0.5, 0.5);
		matrices.multiply(new Quaternionf().rotationY(MathHelper.RADIANS_PER_DEGREE * -facing.asRotation()));
		matrices.multiply(new Quaternionf().rotationZ(MathHelper.RADIANS_PER_DEGREE * 180.0F));
		matrices.translate(0.0, 0.0, Z_FACE);
		final RenderLayer renderLayer = CrtRenderLayers.emissive(texture);
		final VertexConsumer vertexConsumer = vertexConsumers.getBuffer(renderLayer);
		IDrawing.drawTexture(matrices, vertexConsumer, -0.5F, CONTENT_TOP, 1.0F, bandHeight, u1, 0.0F, u2, 1.0F, facing, shadingColor, light);
		matrices.pop();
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
	private static Group findGroup(World world, BlockPos pos, Direction facing, int kind) {
		final int left = countTowards(world, pos, facing.rotateYCounterclockwise(), kind, IBlock.EnumSide.LEFT);
		final int right = countTowards(world, pos, facing.rotateYClockwise(), kind, IBlock.EnumSide.RIGHT);
		return new Group(left, left + 1 + right);
	}

	/**
	 * 从 pos 出发沿 direction 数出本组的格数：遇到 MIDDLE 计入并继续，遇到 endSide（分组端点）计入并停止，
	 * 其它情况（非同类吊板、非同类下方方块、另一分组端点）立即停止。
	 */
	private static int countTowards(World world, BlockPos pos, Direction direction, int kind, IBlock.EnumSide endSide) {
		int count = 0;
		BlockPos current = pos.offset(direction);
		while (world.getBlockState(current).getBlock() instanceof BlockCRTPSDTop1) {
			final BlockState top = world.getBlockState(current);
			final BlockState below = world.getBlockState(current.down());
			if (BlockCRTPSDTop1.getContentKind(top, below) != kind) {
				break;
			}
			final IBlock.EnumSide side = BlockCRTPSDTop1.getCutKind(top) != BlockCRTPSDTop1.CUT_NONE
					? IBlock.getStatePropertySafe(top, IBlock.SIDE_EXTENDED) : sideOf(below);
			if (side == IBlock.EnumSide.MIDDLE) {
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
	private static IBlock.EnumSide sideOf(BlockState state) {
		return state.getBlock() instanceof BlockPSDAPGDoorBase
				? IBlock.getStatePropertySafe(state, IBlock.SIDE)
				: IBlock.getStatePropertySafe(state, IBlock.SIDE_EXTENDED);
	}

	/** 门上方站牌与玻璃上方线路图使用相同的 MTR 走向和真实编号。 */
	private record PSDStationData(String stationName, String previousStationName, String nextStationName, String routeNumber, String stationNumber, int lineColor) {
	}

	/** 吊板站牌数据缓存：每块门的顶部方块每帧都会调用，避免每帧遍历全路网重建对象。 */
	private static final long PSD_DATA_CACHE_TTL_MS = 1000L;
	private static final Map<Long, PSDDataCacheEntry> PSD_DATA_CACHE = new LinkedHashMap<Long, PSDDataCacheEntry>(16, 0.75F, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<Long, PSDDataCacheEntry> eldest) {
			return size() > 64;
		}
	};

	private static final class PSDDataCacheEntry {
		private final PSDStationData data;
		private final long time;

		private PSDDataCacheEntry(PSDStationData data, long time) {
			this.data = data;
			this.time = time;
		}
	}

	private static PSDStationData resolvePSDStationData(long platformId) {
		final long now = System.currentTimeMillis();
		final PSDDataCacheEntry cached = PSD_DATA_CACHE.get(platformId);
		if (cached != null && now - cached.time < PSD_DATA_CACHE_TTL_MS) {
			return cached.data;
		}
		final PSDStationData resolved = resolvePSDStationDataUncached(platformId);
		PSD_DATA_CACHE.put(platformId, new PSDDataCacheEntry(resolved, now));
		return resolved;
	}

	private static PSDStationData resolvePSDStationDataUncached(long platformId) {
		final Station station = MtrData.stationForPlatform(platformId);
		if (station == null || station.name == null) {
			return null;
		}
		final String stationNumber = MtrData.platformName(platformId);
		for (final MtrData.RouteView route : MtrData.routeViewsForPlatform(platformId)) {
			final int index = route.getPlatformIndex(platformId);
			if (index < 0) {
				continue;
			}
			final List<MtrData.RoutePlatformView> stations = route.platforms();
			final int previous = index > 0 ? index - 1 : route.isCircular() ? stations.size() - 1 : -1;
			final int next = index + 1 < stations.size() ? index + 1 : route.isCircular() ? 0 : -1;
			return new PSDStationData(station.name,
					previous < 0 ? null : stations.get(previous).stationName(),
					next < 0 ? null : stations.get(next).stationName(),
					MtrData.routeMapLineNumber(route.routeId(), platformId, route.color(), true), stationNumber, route.color());
		}
		return new PSDStationData(station.name, null, null, "", stationNumber, station.color);
	}
}
