package com.Nanbin.Registry.RegBlock;

import com.Nanbin.Init;
import com.Nanbin.entity.BlockEntityTypes;
import com.Nanbin.mapping.BlockEntityHelper;
import com.Nanbin.mapping.BlockExtension;
import com.Nanbin.mapping.IBlockExtension;
import com.Nanbin.mapping.MtrServerData;
import com.Nanbin.mapping.Registry;
import com.Nanbin.mapping.TranslationProvider;
import com.Nanbin.packet.PacketOpenBlockEntityScreen;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.entity.BlockEntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import org.jetbrains.annotations.Nullable;
import org.mtr.block.BlockEntityExtension;
import org.mtr.block.IBlock;
import org.mtr.core.data.Platform;
import org.mtr.core.data.Route;
import org.mtr.core.data.Station;
import org.mtr.libraries.it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongAVLTreeSet;

import java.util.ArrayList;
import java.util.List;

/**
 * CRT 墙挂铁路指示牌：同一面墙上的相邻方块自动连接成一整块牌，每块占 2 格内容。
 *
 * <p>1.21.1 / MTR 4.1 适配：{@code BlockDirectionalMapper + EntityBlockMapper} → 原版 {@link Block}
 * + {@link BlockEntityProvider}；{@code BlockEntityClientSerializableMapper} → {@link BlockEntityExtension}；
 * {@code readCompoundTag/writeCompoundTag} → {@code readNbt/writeNbt}；线路编号在服务端解析后写入 NBT。</p>
 */
public class BlockCRTRailwaySignWall1 extends BlockExtension implements BlockEntityProvider {

	public static final BooleanProperty LEFT = BooleanProperty.of("left");
	public static final BooleanProperty RIGHT = BooleanProperty.of("right");
	public static final int MAX_RUN = 64;
	public static final int CELLS_PER_BLOCK = 2;

	public BlockCRTRailwaySignWall1(AbstractBlock.Settings settings) {
		super(settings);
		setDefaultState(getDefaultState()
				.with(Properties.HORIZONTAL_FACING, Direction.NORTH)
				.with(LEFT, false)
				.with(RIGHT, false));
	}

	@Override
	public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
		return new BlockEntity(pos, state);
	}

	@Override
	public void addBlockProperties(List<Property<?>> properties) {
		properties.add(Properties.HORIZONTAL_FACING);
		properties.add(LEFT);
		properties.add(RIGHT);
	}

	public static Direction leftDirection(Direction facing) {
		return facing.rotateYCounterclockwise();
	}

	public static Direction rightDirection(Direction facing) {
		return facing.rotateYClockwise();
	}

	public static boolean isWallSign(BlockState state) {
		return state.getBlock() instanceof BlockCRTRailwaySignWall1;
	}

	public static boolean isConnected(BlockState state, Direction facing) {
		return isWallSign(state) && IBlock.getStatePropertySafe(state, Properties.HORIZONTAL_FACING) == facing;
	}

	@Nullable
	public static BlockEntity getBlockEntity(BlockView world, BlockPos pos) {
		final net.minecraft.block.entity.BlockEntity blockEntity = world.getBlockEntity(pos);
		return blockEntity instanceof BlockEntity wallSign ? wallSign : null;
	}

	/** 从任意一格向左侧回溯，找到整块牌的左端。 */
	public static BlockPos findStart(BlockView world, BlockPos pos, BlockState state) {
		if (!isWallSign(state)) {
			return pos;
		}
		final Direction facing = IBlock.getStatePropertySafe(state, Properties.HORIZONTAL_FACING);
		BlockPos start = pos;
		for (int i = 0; i < MAX_RUN; i++) {
			final BlockPos next = start.offset(leftDirection(facing));
			if (!isConnected(world.getBlockState(next), facing)) {
				return start;
			}
			start = next;
		}
		return start;
	}

	/** 从左端向右收集整块牌的所有方块位置。 */
	public static List<BlockPos> collectRun(BlockView world, BlockPos start) {
		final List<BlockPos> positions = new ArrayList<>();
		final BlockState startState = world.getBlockState(start);
		if (!isWallSign(startState)) {
			return positions;
		}
		final Direction facing = IBlock.getStatePropertySafe(startState, Properties.HORIZONTAL_FACING);
		for (int i = 0; i < MAX_RUN; i++) {
			final BlockPos pos = start.offset(rightDirection(facing), i);
			if (!isConnected(world.getBlockState(pos), facing)) {
				break;
			}
			positions.add(pos);
		}
		return positions;
	}

	private static BlockState withConnections(BlockView world, BlockPos pos, BlockState state) {
		final Direction facing = IBlock.getStatePropertySafe(state, Properties.HORIZONTAL_FACING);
		final boolean left = isConnected(world.getBlockState(pos.offset(leftDirection(facing))), facing);
		final boolean right = isConnected(world.getBlockState(pos.offset(rightDirection(facing))), facing);
		return state.with(LEFT, left).with(RIGHT, right);
	}

	@Override
	public BlockState getPlacementState2(ItemPlacementContext ctx) {
		final Direction hitSide = ctx.getSide();
		final boolean horizontal = hitSide != Direction.UP && hitSide != Direction.DOWN;
		final Direction facing = horizontal ? hitSide.getOpposite() : ctx.getHorizontalPlayerFacing();
		final BlockState state = getDefaultState().with(Properties.HORIZONTAL_FACING, facing);
		return withConnections(ctx.getWorld(), ctx.getBlockPos(), state);
	}

	@Override
	public BlockState getStateForNeighborUpdate(BlockState state, Direction direction, BlockState neighborState,
			WorldAccess world, BlockPos pos, BlockPos neighborPos) {
		// 1.21.1 的签名：邻居变化时重算左右连接
		return withConnections(world, pos, state);
	}

	@Override
	public void onPlaced2(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
		if (world.isClient) {
			return;
		}
		// 新方块继承相邻牌面的数据选择，避免中途加长后整块牌丢线路/车站数据
		final Direction facing = IBlock.getStatePropertySafe(state, Properties.HORIZONTAL_FACING);
		BlockEntity source = getBlockEntity(world, pos.offset(leftDirection(facing)));
		if (source == null) {
			source = getBlockEntity(world, pos.offset(rightDirection(facing)));
		}
		final BlockEntity entity = getBlockEntity(world, pos);
		if (entity != null && source != null) {
			entity.copySelectedIds(source.getSelectedIds());
		}
	}

	/** 手持刷子右键：打开 CRT 墙挂牌编辑器（整条牌从左端方块定位）。 */
	@Override
	public ActionResult onUse2(BlockState state, World world, BlockPos pos, PlayerEntity player, BlockHitResult hit) {
		if (world.isClient) {
			return ActionResult.PASS;
		}
		return IBlockExtension.checkHoldingBrush(world, player, () -> {
			final BlockPos start = findStart(world, pos, state);
			if (player instanceof ServerPlayerEntity serverPlayer) {
				Registry.sendPacketToClient(serverPlayer, new PacketOpenBlockEntityScreen(start));
			}
		});
	}

	@Override
	public VoxelShape getOutlineShape2(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		final Direction facing = IBlock.getStatePropertySafe(state, Properties.HORIZONTAL_FACING);
		return IBlock.getVoxelShapeByDirection(0, 3, 0, 16, 13, 2, facing);
	}

	@Override
	public void addTooltips(ItemStack stack, Item.TooltipContext context, List<Text> tooltip, TooltipType type) {
		tooltip.add(TranslationProvider.BRUSH_USE.getMutableText().copy().formatted(Formatting.DARK_GRAY));
	}

	/** 墙挂牌方块实体：2 格内容 + 整条牌共用的数据选择 + 自由布局 JSON。 */
	public static class BlockEntity extends BlockEntityExtension {

		private static final String KEY_SIGN_ID = "wall_sign_id";
		private static final String KEY_SIGN_ID_PREFIX = "wall_sign_id_";
		private static final String KEY_SELECTED_IDS = "selected_ids";
		private static final String KEY_ROUTE_COLORS = "wall_route_colors";
		private static final String KEY_ROUTE_NUMBERS = "wall_route_numbers";
		private static final String KEY_SIGN_LAYOUT = "crt_sign_layout";

		private final String[] signIds = new String[CELLS_PER_BLOCK];
		private final LongAVLTreeSet selectedIds = new LongAVLTreeSet();
		private final Long2ObjectOpenHashMap<String> routeNumbers = new Long2ObjectOpenHashMap<>();
		private String signLayout = "";

		public BlockEntity(BlockPos pos, BlockState state) {
			this(BlockEntityTypes.CRT_RAILWAY_SIGN_WALL_1.get(), pos, state);
		}

		protected BlockEntity(BlockEntityType<?> blockEntityType, BlockPos pos, BlockState state) {
			super(blockEntityType, pos, state);
		}

		public String getSignId(int cell) {
			return cell >= 0 && cell < CELLS_PER_BLOCK ? signIds[cell] : null;
		}

		/** 本方块的两格内容（渲染器用）。 */
		public String[] getSignIds() {
			return signIds.clone();
		}

		public LongAVLTreeSet getSelectedIds() {
			return selectedIds;
		}

		public String getSignLayout() {
			return signLayout == null ? "" : signLayout;
		}

		/** 客户端本地写入（保存后立刻可见；服务端以网络回包为准，不做服务端那套编号解析）。 */
		public void setSignLayoutLocal(String layoutJson) {
			signLayout = layoutJson == null ? "" : layoutJson;
		}

		/** 服务端写入自由布局并同步给客户端。 */
		public void setSignLayout(String layoutJson) {
			signLayout = layoutJson == null ? "" : layoutJson;
			updateRouteNumbersFromServer();
			syncToClients();
		}

		public void copySelectedIds(LongAVLTreeSet ids) {
			selectedIds.clear();
			if (ids != null) {
				selectedIds.addAll(ids);
			}
			updateRouteNumbersFromServer();
			syncToClients();
		}

		/** 服务端写入本方块的两格内容；selectedIds 为整块牌共用的数据选择。 */
		public void setData(String[] newSignIds, LongAVLTreeSet newSelectedIds) {
			for (int i = 0; i < CELLS_PER_BLOCK; i++) {
				final String signId = newSignIds != null && i < newSignIds.length ? newSignIds[i] : null;
				signIds[i] = signId == null || signId.isEmpty() ? null : signId;
			}
			if (newSelectedIds != null) {
				selectedIds.clear();
				selectedIds.addAll(newSelectedIds);
			}
			updateRouteNumbersFromServer();
			syncToClients();
		}

		private void syncToClients() {
			BlockEntityHelper.markDirty(this);
			try {
				if (getWorld() != null && !getWorld().isClient) {
					// 触发 BlockEntityUpdateS2CPacket，客户端拿到新的 NBT 数据
					getWorld().updateListeners(getPos(), getCachedState(), getCachedState(), Block.NOTIFY_LISTENERS);
				}
			} catch (Exception ignored) {
			}
		}

		@Override
		protected void readNbt(NbtCompound nbt) {
			super.readNbt(nbt);
			signLayout = nbt.getString(KEY_SIGN_LAYOUT);
			for (int i = 0; i < CELLS_PER_BLOCK; i++) {
				String signId = nbt.getString(KEY_SIGN_ID_PREFIX + i);
				if (signId.isEmpty() && i == 0) {
					signId = nbt.getString(KEY_SIGN_ID);
				}
				signIds[i] = signId.isEmpty() ? null : signId;
			}
			selectedIds.clear();
			for (final long id : nbt.getLongArray(KEY_SELECTED_IDS)) {
				selectedIds.add(id);
			}
			routeNumbers.clear();
			final long[] colors = nbt.getLongArray(KEY_ROUTE_COLORS);
			final String joined = nbt.getString(KEY_ROUTE_NUMBERS);
			if (!joined.isEmpty()) {
				final String[] numbers = joined.split("\u0001", -1);
				for (int i = 0; i < colors.length && i < numbers.length; i++) {
					routeNumbers.put(colors[i], numbers[i]);
				}
			}
		}

		@Override
		protected void writeNbt(NbtCompound nbt) {
			super.writeNbt(nbt);
			nbt.putString(KEY_SIGN_LAYOUT, signLayout == null ? "" : signLayout);
			for (int i = 0; i < CELLS_PER_BLOCK; i++) {
				nbt.putString(KEY_SIGN_ID_PREFIX + i, signIds[i] == null ? "" : signIds[i]);
			}
			nbt.putString(KEY_SIGN_ID, signIds[0] == null ? "" : signIds[0]);
			nbt.putLongArray(KEY_SELECTED_IDS, selectedIds.toLongArray());
			final long[] colors = routeNumbers.keySet().toLongArray();
			final StringBuilder builder = new StringBuilder();
			for (int i = 0; i < colors.length; i++) {
				if (i > 0) {
					builder.append('\u0001');
				}
				final String number = routeNumbers.get(colors[i]);
				builder.append(number == null ? "" : number);
			}
			nbt.putLongArray(KEY_ROUTE_COLORS, colors);
			nbt.putString(KEY_ROUTE_NUMBERS, builder.toString());
		}

		/** 按 selectedIds 顺序返回已解析的线路编号。 */
		public String[] getRouteNumbers() {
			final List<String> numbers = new ArrayList<>();
			for (final long color : selectedIds.toLongArray()) {
				final String number = routeNumbers.get(color);
				if (number != null && !number.isEmpty()) {
					numbers.add(number);
				}
			}
			return numbers.toArray(new String[0]);
		}

		public String getRouteNumber(long color) {
			final String number = routeNumbers.get(color);
			return number == null ? "" : number;
		}

		/** 服务端解析线路编号（颜色 → Route#getRouteNumber）。 */
		private void updateRouteNumbersFromServer() {
			routeNumbers.clear();
			if (getWorld() == null || getWorld().isClient || selectedIds.isEmpty()) {
				return;
			}
			try {
				final Station station = MtrServerData.findStation(getPos());
				if (station != null) {
					for (final Platform platform : station.savedRails) {
						for (final Route route : platform.routes) {
							final long color = route.getColor();
							if (selectedIds.contains(color) && !routeNumbers.containsKey(color)) {
								final String number = route.getRouteNumber();
								if (number != null && !number.isEmpty()) {
									routeNumbers.put(color, number);
								}
							}
						}
					}
				}
			} catch (Exception e) {
				Init.LOGGER.error("BlockCRTRailwaySignWall: Failed to resolve route numbers at {}", getPos().toShortString(), e);
			}
		}
	}
}
