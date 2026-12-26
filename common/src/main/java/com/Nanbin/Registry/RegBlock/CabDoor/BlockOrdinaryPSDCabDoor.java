package com.Nanbin.Registry.RegBlock.CabDoor;

import mtr.Items;
import mtr.block.BlockPSDTop;
import mtr.block.IBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.DoorBlock;
import net.minecraft.block.BlockSetType;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.enums.DoubleBlockHalf;
import net.minecraft.block.enums.DoorHinge;
import net.minecraft.client.item.TooltipContext;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.text.Style;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

import java.util.List;

public class BlockOrdinaryPSDCabDoor extends DoorBlock {
    protected static final VoxelShape NORTH_SHAPE;
    protected static final VoxelShape SOUTH_SHAPE;
    protected static final VoxelShape EAST_SHAPE;
    protected static final VoxelShape WEST_SHAPE;
    /** 正在执行“拆顶→拆门”的联动，防止互相触发递归。 */
    private static boolean linkingBreak = false;

    static {
        NORTH_SHAPE = Block.createCuboidShape(0, 0, 0, 16, 16, 4);
        SOUTH_SHAPE = Block.createCuboidShape(0, 0, 12, 16, 16, 16);
        EAST_SHAPE = Block.createCuboidShape(12, 0, 0, 16, 16, 16);
        WEST_SHAPE = Block.createCuboidShape(0, 0, 0, 4, 16, 16);
    }

    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, Hand hand, BlockHitResult hit) {
        // 来源在客户端直接 SUCCESS，真正的开关门与提示都在服务端执行，避免双端重复发提示。
        if (world.isClient) {
            return ActionResult.SUCCESS;
        }
        // 来源区分 4 种钥匙（创造/高级/警卫/基础）；MTR 3.6.3 只有 DRIVER_KEY 一种，故这里是等效的单钥匙行为。
        boolean hasKey = player.getMainHandStack().isOf(Items.DRIVER_KEY.get()) || player.getOffHandStack().isOf(Items.DRIVER_KEY.get());
        if (!hasKey) {
            player.sendMessage(Text.translatable("tips.cabdoor.has.nokey"), true);
            return ActionResult.FAIL;
        }
        final BlockState newState = state.cycle(OPEN);
        world.setBlockState(pos, newState, 10);
        player.sendMessage(Text.translatable(newState.get(OPEN) ? "tips.cabdoor.open" : "tips.cabdoor.close"), true);
        return ActionResult.SUCCESS;
    }

    public BlockOrdinaryPSDCabDoor(Settings settings) {
        super(settings, BlockSetType.IRON);
    }

    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack itemStack) {
        super.onPlaced(world, pos, state, placer, itemStack);
        if (world.isClient || !isPairedOrdinaryDoor() || state.get(HALF) != DoubleBlockHalf.LOWER) {
            return;
        }
        // 门放好后，自动在最上方补一块 MTR 的 psd_top，并刷成 PSD_GLASS 的 ROUTE 类型
        final BlockPos topPos = pos.up(2);
        final BlockState above = world.getBlockState(topPos);
        if (above.isAir()) {
            placeTop(world, topPos, world.getBlockState(pos.up()));
        } else if (above.getBlock() instanceof BlockPSDTop) {
            applyTopState(world, topPos, above, world.getBlockState(pos.up()));
        }
    }

    /** 只有 ordinary_psd_cab_door 与上方 MTR 的 psd_top 建立联动；共用本类的 CRT 轿厢门不参与。 */
    private boolean isPairedOrdinaryDoor() {
        return this == com.Nanbin.Blocks.Blocks.ORDINARY_PSD_CAB_DOOR.get();
    }

    @Override
    public void neighborUpdate(BlockState state, World world, BlockPos pos, Block sourceBlock, BlockPos sourcePos, boolean moved) {
        super.neighborUpdate(state, world, pos, sourceBlock, sourcePos, moved);
        if (world.isClient || !isPairedOrdinaryDoor() || state.get(HALF) != DoubleBlockHalf.UPPER) {
            return;
        }
        final BlockPos topPos = pos.up();
        if (!sourcePos.equals(topPos)) {
            return;
        }
        final BlockState topState = world.getBlockState(topPos);
        if (topState.getBlock() instanceof BlockPSDTop) {
            // 上方放了 MTR 的 psd_top：按“MTR PSD_GLASS 上方”的同样的类型同步（ROUTE）
            applyTopState(world, topPos, topState, state);
        } else if (sourceBlock instanceof BlockPSDTop && !linkingBreak) {
            // 上方的 MTR psd_top 被拆除/替换：整扇门（上下两半）一起拆掉
            linkingBreak = true;
            try {
                world.breakBlock(pos.down(), true);
            } finally {
                linkingBreak = false;
            }
        }
    }

    @Override
    public void onBreak(World world, BlockPos pos, BlockState state, PlayerEntity player) {
        super.onBreak(world, pos, state, player);
        if (world.isClient || !isPairedOrdinaryDoor() || linkingBreak) {
            return;
        }
        final BlockPos topPos = state.get(HALF) == DoubleBlockHalf.LOWER ? pos.up(2) : pos.up();
        if (world.getBlockState(topPos).getBlock() instanceof BlockPSDTop) {
            linkingBreak = true;
            try {
                world.breakBlock(topPos, player == null || !player.isCreative(), player);
            } finally {
                linkingBreak = false;
            }
        }
    }

    /** 只同步朝向/左右/范围属性；PERSISTENT 与 ARROW_DIRECTION 保留给 MTR 的剪刀/刷子交互修改。 */
    private static void applyTopState(World world, BlockPos topPos, BlockState topState, BlockState upperDoorState) {
        final BlockState desired = topState
                .with(BlockPSDTop.FACING, upperDoorState.get(FACING))
                .with(BlockPSDTop.SIDE_EXTENDED, IBlock.EnumSide.SINGLE)
                .with(BlockPSDTop.AIR_LEFT, false)
                .with(BlockPSDTop.AIR_RIGHT, false);
        if (!desired.equals(topState)) {
            world.setBlockState(topPos, desired, 3);
        }
    }

    /** 自动补放 MTR 的 psd_top：默认 PERSISTENT=NONE（与刚放到 PSD_GLASS 上方的 MTR 吊板一致）。 */
    private static void placeTop(World world, BlockPos topPos, BlockState upperDoorState) {
        final BlockState topState = mtr.Blocks.PSD_TOP.get().getDefaultState()
                .with(BlockPSDTop.PERSISTENT, BlockPSDTop.EnumPersistent.NONE)
                .with(BlockPSDTop.FACING, upperDoorState.get(FACING))
                .with(BlockPSDTop.SIDE_EXTENDED, IBlock.EnumSide.SINGLE)
                .with(BlockPSDTop.AIR_LEFT, false)
                .with(BlockPSDTop.AIR_RIGHT, false);
        world.setBlockState(topPos, topState, 3);
    }

    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        Direction direction = (Direction)state.get(FACING);
        boolean bl = !(Boolean)state.get(OPEN);
        boolean bl2 = state.get(HINGE) == DoorHinge.RIGHT;
        switch (direction) {
            case WEST:
            default:
                return bl ? WEST_SHAPE : (bl2 ? SOUTH_SHAPE : NORTH_SHAPE);
            case NORTH:
                return bl ? NORTH_SHAPE : (bl2 ? WEST_SHAPE : EAST_SHAPE);
            case EAST:
                return bl ? EAST_SHAPE : (bl2 ? NORTH_SHAPE : SOUTH_SHAPE);
            case SOUTH:
                return bl ? SOUTH_SHAPE : (bl2 ? EAST_SHAPE : WEST_SHAPE);
        }
    }

    public void appendTooltip(ItemStack itemStack, BlockView blockGetter, List<Text> tooltip, TooltipContext tooltipFlag) {
        tooltip.add(mtr.mappings.Text.translatable("tooltip.nanbin.block.cab_door", new Object[0]).setStyle(Style.EMPTY.withColor(Formatting.GRAY)));
    }
}
