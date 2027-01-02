package com.Nanbin.Registry.RegBlock;

import com.Nanbin.Init;
import com.Nanbin.entity.BlockEntityTypes;
import com.Nanbin.mapping.Registry;
import com.Nanbin.packet.PacketHandler;
import it.unimi.dsi.fastutil.longs.LongArrayList;
import mtr.Items;
import mtr.client.ClientData;
import mtr.data.Route;
import mtr.mappings.BlockEntityClientSerializableMapper;
import net.minecraft.block.BlockState;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

/**
 * CRT 换乘指示贴纸：贴地的纯渲染方块（无方块模型、无碰撞体积），
 * 规格 2250×1050 mm（2.25×1.05 格，即 1500×700 mm 原型的 1.5 倍），
 * 内容为「线路色箭头 + 换乘N号线 / Transfer to Line N + 线路编号圆徽」。
 * 选区/碰撞形状仅贴地 0.1 格高，方便贴地放置与选中，不阻挡行走。
 *
 * <p><b>配置</b>：刷子右键打开 {@link com.Nanbin.client.Screen.CRTTransferSignScreen}（NanbinUI 风格），
 * 可调整旋转角度、位移（X/Y/Z）与换乘线路；换乘线路的选择调用 MTR 原版的
 * {@code DashboardListSelectorScreen}。选中的线路 ID 存在方块实体里，
 * 渲染时按 MTR 线路数据解析颜色与编号（同 {@link BlockCRTStationName1} 的做法）。</p>
 *
 * <p>渲染由 {@link com.Nanbin.client.Render.RenderCRTTransferSign} 完成，
 * 每条线路按 1500:700 严格等比缩放铺在地面上（多条线路并列居中排列）。</p>
 */
public class BlockCRTTransferSign extends HorizontalFacingBlock implements BlockEntityProvider {

	public static final DirectionProperty FACING = HorizontalFacingBlock.FACING;
	/** 贴地选区高度（格）：仅 0.1F，避免影响行走与方块交互。 */
	private static final float OUTLINE_HEIGHT = 0.1F;
	/** 贴纸尺寸（格）：1500×700 mm 原型的 1.5 倍 = 2250×1050 mm = 2.25×1.05 格。 */
	public static final float STICKER_LONG = 2.25F;
	public static final float STICKER_SHORT = 1.05F;

	public BlockCRTTransferSign(Settings settings) {
		super(settings);
		setDefaultState(getDefaultState().with(FACING, Direction.NORTH));
	}

	@Override
	public BlockState getPlacementState(ItemPlacementContext ctx) {
		return getDefaultState().with(FACING, ctx.getHorizontalPlayerFacing());
	}

	/** 贴地薄片选区（无碰撞体积，由 Settings.noCollision() 保证），长边随朝向旋转。 */
	@Override
	public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		final long alongZ = state.get(FACING).getAxis() == Direction.Axis.Z ? 1 : 0;
		final float halfLong = STICKER_LONG / 2F;
		final float halfShort = STICKER_SHORT / 2F;
		return alongZ == 1
				? VoxelShapes.cuboid(0.5F - halfShort, 0F, 0.5F - halfLong, 0.5F + halfShort, OUTLINE_HEIGHT, 0.5F + halfLong)
				: VoxelShapes.cuboid(0.5F - halfLong, 0F, 0.5F - halfShort, 0.5F + halfLong, OUTLINE_HEIGHT, 0.5F + halfShort);
	}

	@Override
	public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		return VoxelShapes.empty();
	}

	@Override
	public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, Hand hand, BlockHitResult hit) {
		if (player.isHolding(Items.BRUSH.get())) {
			if (!world.isClient) {
				Registry.sendPacketToClient((ServerPlayerEntity) player, PacketHandler.PACKET_OPEN_CRT_TRANSFER_SIGN, buf -> buf.writeBlockPos(pos));
			}
			return ActionResult.SUCCESS;
		}
		return ActionResult.PASS;
	}

	@Override
	protected void appendProperties(StateManager.Builder<net.minecraft.block.Block, BlockState> builder) {
		builder.add(FACING);
	}

	@Override
	public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
		return new BlockEntity(pos, state);
	}

	/**
	 * 方块实体：保存换乘线路 ID 列表与变换参数（旋转角度、位移）。
	 * 继承 MTR 的 {@link BlockEntityClientSerializableMapper}，{@link #syncData()} 会同步到客户端。
	 */
	public static class BlockEntity extends BlockEntityClientSerializableMapper {

		/** 最多同时显示几条换乘线路（配置界面与渲染都按此上限截断）。 */
		public static final int MAX_LINES = 8;

		private static final String KEY_ROUTE_IDS = "route_ids";
		private static final String KEY_ROTATION = "rotation";
		private static final String KEY_OFFSET_X = "offset_x";
		private static final String KEY_OFFSET_Y = "offset_y";
		private static final String KEY_OFFSET_Z = "offset_z";

		private final LongArrayList routeIds = new LongArrayList();
		/** 地面内旋转角度（度）：俯视顺时针为正（叠加在方块朝向上）。 */
		private float rotation;
		/** 位移（格）：X 右为正、Y 抬高为正、Z 朝箭头方向为正（相对方块朝向，与旋转角无关）。 */
		private float offsetX;
		private float offsetY;
		private float offsetZ;

		public BlockEntity(BlockPos pos, BlockState state) {
			super(BlockEntityTypes.CRT_TRANSFER_SIGN.get(), pos, state);
		}

		public long[] getRouteIds() {
			return routeIds.toLongArray();
		}

		public float getRotation() {
			return rotation;
		}

		public float getOffsetX() {
			return offsetX;
		}

		public float getOffsetY() {
			return offsetY;
		}

		public float getOffsetZ() {
			return offsetZ;
		}

		/** 保存配置（服务端收到 C2S 包后调用）：替换线路列表与变换参数并同步到客户端。 */
		public void setData(long[] newRouteIds, float newRotation, float newOffsetX, float newOffsetY, float newOffsetZ) {
			routeIds.clear();
			if (newRouteIds != null) {
				for (final long id : newRouteIds) {
					if (id != 0 && routeIds.size() < MAX_LINES && !routeIds.contains(id)) {
						routeIds.add(id);
					}
				}
			}
		rotation = Math.max(-360F, Math.min(360F, newRotation));
		// 位移限制在 ±3 m（3 格）以内
		offsetX = Math.max(-3F, Math.min(3F, newOffsetX));
		offsetY = Math.max(-3F, Math.min(3F, newOffsetY));
		offsetZ = Math.max(-3F, Math.min(3F, newOffsetZ));
			markDirty();
			syncData();
		}

		/** 按当前选中的线路顺序解析渲染数据（仅限客户端调用：依赖 mtr.client.ClientData）。 */
		public List<TransferLine> getResolvedLines() {
			final List<TransferLine> lines = new ArrayList<>();
			for (int i = 0; i < routeIds.size(); i++) {
				final TransferLine line = resolveLine(routeIds.getLong(i));
				if (line != null) {
					lines.add(line);
				}
			}
			return lines;
		}

		/**
		 * 把一条 MTR 线路解析成换乘指示牌的显示数据。
		 * 线路名规则同 MTR：{@code 中文|English||隐藏段}；线路编号优先取 lightRailRouteNumber，
		 * 否则从中文线路名推导（见 {@link BlockCRTStationName1.BlockEntity#routeNumberOf(Route)}）。
		 *
		 * @return 线路已不存在（被删/数据未同步）时返回 null
		 */
		public static TransferLine resolveLine(long routeId) {
			final Route route = findRoute(routeId);
			if (route == null) {
				return null;
			}
			final String zhName = zhName(route);
			final String enName = enName(route);
			final String rawNumber = BlockCRTStationName1.BlockEntity.routeNumberOf(route);
			final String number = circleNumber(rawNumber, zhName);
			final String zh = rawNumber.isEmpty() ? zhName : rawNumber;
			final String zhLabel = zh.isEmpty() ? "" : "换乘" + (zh.endsWith("线") ? zh : zh + "号线");
			final String enLabel = enName.isEmpty() ? "Transfer to Line " + number : "Transfer to " + enName;
			return new TransferLine(routeId, route.color, number, zhLabel, enLabel);
		}

		private static Route findRoute(long routeId) {
			if (routeId == 0) {
				return null;
			}
			try {
				final Route route = ClientData.DATA_CACHE.routeIdMap.get(routeId);
				if (route != null) {
					return route;
				}
				for (final Route candidate : ClientData.ROUTES) {
					if (candidate.id == routeId) {
						return candidate;
					}
				}
			} catch (Exception e) {
				Init.LOGGER.error("[CRTTransferSign]: Error resolving route {}", routeId, e);
			}
			return null;
		}

		/** 线路名的中文段（{@code ||} 之后为隐藏段，{@code |} 之前为中文）。 */
		private static String zhName(Route route) {
			final String visible = route.name == null ? "" : route.name.split("\\|\\|", -1)[0];
			final int bar = visible.indexOf('|');
			return (bar >= 0 ? visible.substring(0, bar) : visible).trim();
		}

		/** 线路名的英文段（{@code |} 之后），没有则为空串。 */
		private static String enName(Route route) {
			final String visible = route.name == null ? "" : route.name.split("\\|\\|", -1)[0];
			final int bar = visible.indexOf('|');
			return bar >= 0 && bar + 1 < visible.length() ? visible.substring(bar + 1).trim() : "";
		}

		/** 圆徽里的编号：去掉「号线 / 线」后缀（"3号线" → "3"、"环线" → "环"），去不干净就保留原文。 */
		private static String circleNumber(String rawNumber, String zhName) {
			final String text = rawNumber == null || rawNumber.isEmpty() ? zhName : rawNumber;
			String stripped = text == null ? "" : text.trim();
			if (stripped.endsWith("号线")) {
				stripped = stripped.substring(0, stripped.length() - 2).trim();
			} else if (stripped.endsWith("线")) {
				stripped = stripped.substring(0, stripped.length() - 1).trim();
			}
			return stripped.isEmpty() ? (text == null ? "" : text) : stripped;
		}

		@Override
		public void readCompoundTag(NbtCompound nbt) {
			super.readCompoundTag(nbt);
			routeIds.clear();
			for (final long id : nbt.getLongArray(KEY_ROUTE_IDS)) {
				if (id != 0 && routeIds.size() < MAX_LINES && !routeIds.contains(id)) {
					routeIds.add(id);
				}
			}
			rotation = nbt.getFloat(KEY_ROTATION);
			offsetX = nbt.getFloat(KEY_OFFSET_X);
			offsetY = nbt.getFloat(KEY_OFFSET_Y);
			offsetZ = nbt.getFloat(KEY_OFFSET_Z);
		}

		@Override
		public void writeCompoundTag(NbtCompound nbt) {
			super.writeCompoundTag(nbt);
			nbt.putLongArray(KEY_ROUTE_IDS, routeIds.toLongArray());
			nbt.putFloat(KEY_ROTATION, rotation);
			nbt.putFloat(KEY_OFFSET_X, offsetX);
			nbt.putFloat(KEY_OFFSET_Y, offsetY);
			nbt.putFloat(KEY_OFFSET_Z, offsetZ);
		}

		/** 一条换乘线路的渲染数据：线路色、圆徽编号、中英文文字。 */
		public record TransferLine(long routeId, int color, String number, String zhLabel, String enLabel) {

			/** 配置界面列表里的一行文字。 */
			public String label() {
				if (zhLabel.isEmpty()) {
					return enLabel;
				}
				return enLabel.isEmpty() ? zhLabel : zhLabel + " / " + enLabel;
			}
		}
	}
}
