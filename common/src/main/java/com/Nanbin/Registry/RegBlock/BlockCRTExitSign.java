package com.Nanbin.Registry.RegBlock;

import com.Nanbin.entity.BlockEntityTypes;
import com.Nanbin.mapping.Registry;
import com.Nanbin.mapping.TranslationProvider;
import com.Nanbin.packet.PacketHandler;
import mtr.Items;
import mtr.block.IBlock;
import mtr.mappings.BlockEntityClientSerializableMapper;
import net.minecraft.block.Block;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.item.TooltipContext;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.nbt.NbtList;
import net.minecraft.nbt.NbtString;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * CRT 出口指示牌：1 格宽 × 3 格高（bottom / middle / top）的多格方块。
 *
 * <p>方块模型见 {@code crt_exit_sign_bottom/middle/top.json}：主体为深灰色外壳，
 * 正面（模型 {@code south} 面）的三个纯黑面拼成 14 × 45 像素的整块牌面，
 * 由 {@link com.Nanbin.client.Render.RenderCRTExitSign} 在整块牌面上绘制黄底出口信息
 * （见 {@link com.Nanbin.client.Drawing.ExitSignRenderer}）。</p>
 *
 * <p><b>朝向</b>：{@link #FACING} 与其它贴墙牌一致，指向墙内；可见正面为 {@link #FACING} 的反方向。
 * 模型 {@code front} 为 {@code south} 面，因此 {@code facing=north} 对应模型 {@code y=0}。</p>
 *
 * <p><b>放置 / 破坏</b>：放置时以点击位置为最下层，一次性补全上方两格；上方两格有阻挡则不放置。
 * 破坏任意一格会连带清除同组另外两格（同一朝向、对应层高）。</p>
 *
 * <p><b>配置</b>：刷子右键任意一格打开 {@link com.Nanbin.client.Screen.CRTExitSignScreen}，
 * 可选箭头方向（左 / 右 / 上 / 下）与出口（出口数据来自 MTR 车站数据，选择直接使用 MTR 原版
 * 列表选择屏；也可从配置界面直接打开 MTR 原版车站编辑屏编辑出口）。配置数据保存在最下层
 * 方块实体上并同步到客户端，渲染只由最下层方块实体负责。</p>
 */
public class BlockCRTExitSign extends HorizontalFacingBlock implements BlockEntityProvider {

	public static final DirectionProperty FACING = HorizontalFacingBlock.FACING;
	/** 三格结构中的层高。 */
	public static final EnumProperty<Part> PART = EnumProperty.of("part", Part.class);

	public BlockCRTExitSign(Settings settings) {
		super(settings);
		setDefaultState(getDefaultState().with(FACING, Direction.NORTH).with(PART, Part.BOTTOM));
	}

	@Override
	protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
		builder.add(FACING, PART);
	}

	@Override
	public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
		return new BlockEntity(pos, state);
	}

	/**
	 * 以点击位置为最下层放置整组三格方块；上方两格必须可替换，否则取消放置。
	 * 朝向规则同 {@link BlockCRTRailwaySignWall1}：点击水平墙面时贴墙（可见面朝玩家），
	 * 点击上下表面时退化为玩家朝向。
	 */
	@Override
	@Nullable
	public BlockState getPlacementState(ItemPlacementContext ctx) {
		final Direction hitSide = ctx.getSide();
		final Direction facing = hitSide.getAxis().isHorizontal() ? hitSide.getOpposite() : ctx.getHorizontalPlayerFacing();
		final World world = ctx.getWorld();
		final BlockPos basePos = ctx.getBlockPos();
		final BlockPos middlePos = basePos.up();
		final BlockPos topPos = basePos.up(2);
		if (world.isOutOfHeightLimit(topPos)) {
			return null;
		}
		if (!canReplace(ctx, world.getBlockState(middlePos)) || !canReplace(ctx, world.getBlockState(topPos))) {
			return null;
		}
		final BlockState baseState = getDefaultState().with(FACING, facing);
		// 先放上方两格，最下层由 ItemPlacementContext 用返回的 state 放置
		world.setBlockState(middlePos, baseState.with(PART, Part.MIDDLE), 3);
		world.setBlockState(topPos, baseState.with(PART, Part.TOP), 3);
		return baseState.with(PART, Part.BOTTOM);
	}

	private static boolean canReplace(ItemPlacementContext ctx, BlockState state) {
		return state.isAir() || state.canReplace(ctx);
	}

	/** 找到同组三格中最下层的位置；结构不完整或朝向不一致时返回 null。 */
	@Nullable
	public static BlockPos findBottomPos(BlockView world, BlockPos pos, BlockState state) {
		if (!(state.getBlock() instanceof BlockCRTExitSign)) {
			return null;
		}
		final Direction facing = state.get(FACING);
		final BlockPos basePos = pos.offset(Direction.DOWN, state.get(PART).ordinal());
		if (!isSameGroup(world.getBlockState(basePos), facing, Part.BOTTOM)) {
			return null;
		}
		if (!isSameGroup(world.getBlockState(basePos.up()), facing, Part.MIDDLE)) {
			return null;
		}
		if (!isSameGroup(world.getBlockState(basePos.up(2)), facing, Part.TOP)) {
			return null;
		}
		return basePos;
	}

	private static boolean isSameGroup(BlockState state, Direction facing, Part part) {
		return state.getBlock() instanceof BlockCRTExitSign && state.get(FACING) == facing && state.get(PART) == part;
	}

	@Override
	public void onBreak(World world, BlockPos pos, BlockState state, PlayerEntity player) {
		if (!world.isClient) {
			final BlockPos basePos = findBottomPos(world, pos, state);
			if (basePos != null) {
				final Direction facing = state.get(FACING);
				for (int y = 0; y < 3; y++) {
					final BlockPos otherPos = basePos.up(y);
					if (otherPos.equals(pos)) {
						continue;
					}
					final BlockState otherState = world.getBlockState(otherPos);
					if (otherState.getBlock() instanceof BlockCRTExitSign
							&& otherState.get(FACING) == facing
							&& otherState.get(PART).ordinal() == y) {
						world.setBlockState(otherPos, Blocks.AIR.getDefaultState(), 3);
					}
				}
			}
		}
		super.onBreak(world, pos, state, player);
	}

	@Override
	public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, Hand hand, BlockHitResult hit) {
		if (player.isHolding(Items.BRUSH.get())) {
			if (!world.isClient) {
				final BlockPos basePos = findBottomPos(world, pos, state);
				if (basePos != null) {
					Registry.sendPacketToClient((ServerPlayerEntity) player, PacketHandler.PACKET_OPEN_CRT_EXIT_SIGN, buf -> buf.writeBlockPos(basePos));
				}
			}
			return ActionResult.SUCCESS;
		}
		return ActionResult.PASS;
	}

	@Override
	public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
		final Direction facing = state.get(FACING);
		// 与模型外形一致：上 / 下两格含整宽端盖（0..16），中间格为主体（1..15），厚度 0..2 像素
		return switch (state.get(PART)) {
			case BOTTOM -> IBlock.getVoxelShapeByDirection(0, 1, 0, 16, 16, 2, facing);
			case MIDDLE -> IBlock.getVoxelShapeByDirection(1, 0, 0, 15, 16, 2, facing);
			case TOP -> IBlock.getVoxelShapeByDirection(0, 0, 0, 16, 16, 2, facing);
		};
	}

	@Override
	public void appendTooltip(ItemStack stack, @Nullable BlockView world, List<Text> tooltip, TooltipContext options) {
		tooltip.add(TranslationProvider.BRUSH_USE.getMutableText().copy().formatted(Formatting.DARK_GRAY));
	}

	/** 三格结构的层高，{@link #asString()} 与模型名 / 方块状态属性值一致。 */
	public enum Part implements StringIdentifiable {
		BOTTOM("bottom"),
		MIDDLE("middle"),
		TOP("top");

		private final String name;

		Part(String name) {
			this.name = name;
		}

		@Override
		public String asString() {
			return name;
		}
	}

	/** 牌面箭头方向（相对观察者）。 */
	public enum Arrow implements StringIdentifiable {
		LEFT("left"),
		RIGHT("right"),
		UP("up"),
		DOWN("down");

		private final String id;

		Arrow(String id) {
			this.id = id;
		}

		public String getId() {
			return id;
		}

		@Override
		public String asString() {
			return id;
		}

		public static Arrow byId(@Nullable String id) {
			if (id != null) {
				for (final Arrow arrow : values()) {
					if (arrow.id.equals(id)) {
						return arrow;
					}
				}
			}
			return LEFT;
		}
	}

	/**
	 * 方块实体：保存箭头方向与所选出口名列表（按显示顺序）。
	 * 仅最下层方块实体承载数据；数据变化后通过 {@link #syncData()} 同步到客户端渲染端。
	 */
	public static class BlockEntity extends BlockEntityClientSerializableMapper {

		/** 一块牌最多同时显示的出口数（超出自动截断，渲染端会等比缩小字号）。 */
		public static final int MAX_EXITS = 6;
		private static final int MAX_EXIT_NAME_LENGTH = 32;

		private static final String KEY_ARROW = "arrow";
		private static final String KEY_EXITS = "exits";

		private Arrow arrow = Arrow.LEFT;
		private final List<String> exitNames = new ArrayList<>();

		public BlockEntity(BlockPos pos, BlockState state) {
			super(BlockEntityTypes.CRT_EXIT_SIGN.get(), pos, state);
		}

		public Arrow getArrow() {
			return arrow == null ? Arrow.LEFT : arrow;
		}

		public List<String> getExitNames() {
			return new ArrayList<>(exitNames);
		}

		/** 服务端写入配置并同步客户端：截断数量、去重、过滤空白与超长名称。 */
		public void setData(@Nullable Arrow newArrow, @Nullable List<String> newExitNames) {
			arrow = newArrow == null ? Arrow.LEFT : newArrow;
			exitNames.clear();
			if (newExitNames != null) {
				for (final String rawName : newExitNames) {
					if (rawName == null) {
						continue;
					}
					final String name = rawName.trim();
					if (name.isEmpty() || name.length() > MAX_EXIT_NAME_LENGTH || exitNames.contains(name)) {
						continue;
					}
					if (exitNames.size() >= MAX_EXITS) {
						break;
					}
					exitNames.add(name);
				}
			}
			markDirty();
			syncData();
		}

		@Override
		public void readCompoundTag(NbtCompound nbt) {
			super.readCompoundTag(nbt);
			arrow = Arrow.byId(nbt.getString(KEY_ARROW));
			exitNames.clear();
			final NbtList list = nbt.getList(KEY_EXITS, NbtElement.STRING_TYPE);
			for (int i = 0; i < list.size() && exitNames.size() < MAX_EXITS; i++) {
				final String name = list.getString(i).trim();
				if (!name.isEmpty() && name.length() <= MAX_EXIT_NAME_LENGTH && !exitNames.contains(name)) {
					exitNames.add(name);
				}
			}
		}

		@Override
		public void writeCompoundTag(NbtCompound nbt) {
			super.writeCompoundTag(nbt);
			nbt.putString(KEY_ARROW, getArrow().getId());
			final NbtList list = new NbtList();
			for (final String name : exitNames) {
				list.add(NbtString.of(name));
			}
			nbt.put(KEY_EXITS, list);
		}
	}
}
