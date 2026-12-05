package com.Nanbin.Registry.RegBlock;

import com.Nanbin.Blocks.Blocks;
import com.Nanbin.Items.Items;
import com.Nanbin.entity.BlockEntityTypes;
import mtr.block.BlockPSDAPGDoorBase;
import mtr.block.BlockPSDAPGGlassBase;
import mtr.block.BlockPSDAPGGlassEndBase;
import mtr.block.BlockPSDTop;
import mtr.block.IBlock;
import mtr.mappings.BlockEntityMapper;
import mtr.mappings.EntityBlockMapper;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.Item;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Property;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * CRT 第一代高屏蔽门吊板（屏蔽门上方的横贯板），继承 MTR 的 {@link BlockPSDTop}：
 * 属性、左右悬空判断、persistent 切换、碰撞箱与贴图均与 MTR 的 psd_top 一致。
 *
 * <p>区别在于吊板本身承载 MTR 标准导视，由 {@link com.Nanbin.client.Render.RenderCRTPSDTop1}
 * 绘制本站台的线路图 / 方向箭头。
 *
 * <p><b>剪刀右键</b>：把整排连续吊板下方的屏蔽门（门体／玻璃／端玻璃）收起来，只留吊板；
 * 再剪一次按原样放回。被收起的方块状态按格记在吊板的方块实体里，跨存档保留。
 * MTR 的 {@link BlockPSDTop} 本身不做任何修改，刷子等原有交互照旧。
 */
public class BlockCRTPSDTop1 extends BlockPSDTop implements EntityBlockMapper {

    /** 吊板下方的屏蔽门高度：门与玻璃都分上下两格。 */
    private static final int PSD_HEIGHT = 2;
    /** 一次剪刀最多带动的连续吊板格数，避免误点一下收掉整条站台。 */
    private static final int MAX_RUN = 64;

    /** 未收起：下方还压着屏蔽门。 */
    public static final int CUT_NONE = 0;
    /** 已收起，原来下方是门体。 */
    public static final int CUT_DOOR = 1;
    /** 已收起，原来下方是玻璃。 */
    public static final int CUT_GLASS = 2;
    /** 已收起，原来下方是端玻璃。 */
    public static final int CUT_GLASS_END = 3;

    /**
     * 收起标记：0 = 下方仍有屏蔽门，1/2/3 = 已被剪刀收起，数值记录原来下方是哪一种。
     * 记在方块状态而不是方块实体上，客户端渲染器才能继续按原来的门／玻璃画导视。
     */
    public static final IntProperty CUT_KIND = IntProperty.of("cut_kind", CUT_NONE, CUT_GLASS_END);

    public BlockCRTPSDTop1() {
        setDefaultState(getDefaultState().with(CUT_KIND, CUT_NONE));
    }

    @Override
    public BlockEntityMapper createBlockEntity(BlockPos blockPos, BlockState blockState) {
        return new BlockEntity(blockPos, blockState);
    }

    /** 父类会返回 MTR 的 psd_top 物品，这里改回本模组的吊板物品。 */
    @Override
    public Item asItem() {
        return Items.CRT_PSD_TOP_1.get();
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        super.appendProperties(builder);
        builder.add(CUT_KIND);
    }

    /** 剪刀只处理 CRT 吊板；其余交互（包括刷子）交还给 MTR。 */
    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos, PlayerEntity player, Hand hand, BlockHitResult hit) {
        if (player.getStackInHand(hand).isOf(net.minecraft.item.Items.SHEARS)) {
            if (world.isClient()) {
                return ActionResult.SUCCESS;
            }
            // 下方没有 CRT 屏蔽门可收时，仍按 MTR 原来的剪刀行为（切 persistent 标识）走
            return toggleCut(world, pos, state) ? ActionResult.SUCCESS : super.onUse(state, world, pos, player, hand, hit);
        }
        return super.onUse(state, world, pos, player, hand, hit);
    }

    /**
     * 收起后吊板下方是空气，父类会把这种吊板变回空气，这里让已收起的吊板原样保留，
     * 状态（悬空侧、分组方向）也一并冻结，恢复时不用再算一遍。
     */
    @Override
    public BlockState getStateForNeighborUpdate(BlockState state, Direction direction, BlockState neighborState, WorldAccess world, BlockPos pos, BlockPos neighborPos) {
        if (direction == Direction.DOWN && getCutKind(state) != CUT_NONE) {
            return state;
        }
        return super.getStateForNeighborUpdate(state, direction, neighborState, world, pos, neighborPos);
    }

    /** 方块状态里的收起标记。 */
    public static int getCutKind(BlockState state) {
        return state.contains(CUT_KIND) ? state.get(CUT_KIND) : CUT_NONE;
    }

    /**
     * 本格吊板该画什么：已收起就用记下的种类，没收起就看下方方块。
     * 渲染器的导视选择与分组都走这一个判断，收起前后画的内容保持一致。
     */
    public static int getContentKind(BlockState top, BlockState below) {
        final int cutKind = getCutKind(top);
        if (cutKind != CUT_NONE) {
            return cutKind;
        }
        final Object belowData = below.getBlock();
        if (belowData instanceof BlockPSDAPGDoorBase) {
            return CUT_DOOR;
        }
        if (belowData instanceof BlockPSDAPGGlassEndBase) {
            return CUT_GLASS_END;
        }
        if (belowData instanceof BlockPSDAPGGlassBase) {
            return CUT_GLASS;
        }
        return below.isAir() ? CUT_NONE : CUT_GLASS;
    }

    /** 整排连续吊板一起收起或恢复；返回是否真的处理了这次右键。 */
    private static boolean toggleCut(World world, BlockPos pos, BlockState state) {
        final List<BlockPos> run = collectRun(world, pos, state);
        for (BlockPos runPos : run) {
            if (getCutKind(world.getBlockState(runPos)) != CUT_NONE) {
                restore(world, run);
                return true;
            }
        }
        return cut(world, run);
    }

    /** 收集同朝向、左右相连的吊板格。 */
    private static List<BlockPos> collectRun(World world, BlockPos pos, BlockState state) {
        final Direction facing = IBlock.getStatePropertySafe(state, FACING);
        final List<BlockPos> run = new ArrayList<>();
        run.add(pos);
        collectTowards(world, pos, facing.rotateYClockwise(), facing, run);
        collectTowards(world, pos, facing.rotateYCounterclockwise(), facing, run);
        return run;
    }

    private static void collectTowards(World world, BlockPos pos, Direction direction, Direction facing, List<BlockPos> run) {
        BlockPos current = pos;
        for (int i = 0; i < MAX_RUN; i++) {
            current = current.offset(direction);
            final BlockState neighbor = world.getBlockState(current);
            if (!(neighbor.getBlock() instanceof BlockCRTPSDTop1)) {
                return;
            }
            if (IBlock.getStatePropertySafe(neighbor, FACING) != facing) {
                return;
            }
            run.add(current);
        }
    }

    /** 记下每格下方的门／玻璃，只清掉 CRT 屏蔽门的方块，别的东西不动；返回是否收到东西。 */
    private static boolean cut(World world, List<BlockPos> run) {
        final Map<BlockPos, List<String>> snapshots = new LinkedHashMap<>();
        for (BlockPos runPos : run) {
            final BlockState lowerState = world.getBlockState(runPos.down());
            if (!(world.getBlockEntity(runPos) instanceof BlockEntity) || !isCrtPsd(lowerState.getBlock())) {
                // 这一格下方不是本模组的屏蔽门：不动，也不标收起，免得把别的东西挡掉
                continue;
            }
            final List<String> entries = new ArrayList<>();
            entries.add(encode(lowerState));
            final BlockState upperState = world.getBlockState(runPos.down(PSD_HEIGHT));
            entries.add(isCrtPsd(upperState.getBlock()) ? encode(upperState) : "");
            snapshots.put(runPos, entries);
        }
        if (snapshots.isEmpty()) {
            return false;
        }

        // 先写收起标记再清门：清门会触发吊板的邻居更新，标记没写好的话父类会把吊板变成空气。
        for (Map.Entry<BlockPos, List<String>> entry : snapshots.entrySet()) {
            final BlockPos runPos = entry.getKey();
            final int kind = kindOf(world.getBlockState(runPos.down()).getBlock());
            final BlockState below = world.getBlockState(runPos.down());
            final IBlock.EnumSide side = kind == CUT_DOOR ? below.get(SIDE) : below.get(SIDE_EXTENDED);
            world.setBlockState(runPos, world.getBlockState(runPos).with(CUT_KIND, kind).with(SIDE_EXTENDED, side), Block.NOTIFY_LISTENERS);
            // 类型写全限定名：本类的内部类也叫 BlockEntity，会遮住映射层的 BlockEntity。
            final net.minecraft.block.entity.BlockEntity blockEntity = world.getBlockEntity(runPos);
            if (blockEntity != null && blockEntity instanceof BlockEntity) {
                ((BlockEntity) blockEntity).setCutStates(entry.getValue());
            }
        }

        for (Map.Entry<BlockPos, List<String>> entry : snapshots.entrySet()) {
            final List<String> entries = entry.getValue();
            for (int i = 0; i < entries.size(); i++) {
                if (!entries.get(i).isEmpty()) {
                    world.setBlockState(entry.getKey().down(i + 1), net.minecraft.block.Blocks.AIR.getDefaultState(), Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                }
            }
        }
        return true;
    }

    /** 按记下的状态把门／玻璃放回原位；下方已经被别的东西占住的格子跳过。 */
    private static void restore(World world, List<BlockPos> run) {
        for (BlockPos runPos : run) {
            final net.minecraft.block.entity.BlockEntity blockEntity = world.getBlockEntity(runPos);
            if (blockEntity == null || !(blockEntity instanceof BlockEntity)) {
                continue;
            }
            final List<String> entries = ((BlockEntity) blockEntity).getCutStates();
            // 一列必须能完整复原，避免用玩家后来放置的方块覆盖记录或留下半扇门。
            if (entries.isEmpty()) continue;
            boolean canRestore = true;
            for (int i = 0; i < entries.size(); i++) {
                final String encoded = entries.get(i);
                if (!encoded.isEmpty() && (!world.getBlockState(runPos.down(i + 1)).isAir() || decode(encoded) == null)) {
                    canRestore = false;
                    break;
                }
            }
            if (!canRestore) continue;
            // 从下往上，并禁止中途的形状更新改写已存的分组与上下半格。
            for (int i = entries.size() - 1; i >= 0; i--) {
                final String encoded = entries.get(i);
                final BlockPos target = runPos.down(i + 1);
                if (encoded.isEmpty() || !world.getBlockState(target).isAir()) {
                    continue;
                }
                final BlockState restoredState = decode(encoded);
                if (restoredState != null) {
                    world.setBlockState(target, restoredState, Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
                }
            }
            ((BlockEntity) blockEntity).clearCutStates();
            world.setBlockState(runPos, world.getBlockState(runPos).with(CUT_KIND, CUT_NONE), Block.NOTIFY_LISTENERS);
        }
    }

    private static boolean isCrtPsd(Block block) {
        final Object data = block;
        return data instanceof BlockCRTPSDDoor1 || data instanceof BlockCRTPSDGlass1 || data instanceof BlockCRTPSDGlassEnd1;
    }

    private static int kindOf(Block block) {
        final Object data = block;
        if (data instanceof BlockCRTPSDDoor1) {
            return CUT_DOOR;
        }
        if (data instanceof BlockCRTPSDGlassEnd1) {
            return CUT_GLASS_END;
        }
        if (data instanceof BlockCRTPSDGlass1) {
            return CUT_GLASS;
        }
        return CUT_NONE;
    }

    private static Block blockForKind(int kind) {
        switch (kind) {
            case CUT_DOOR:
                return Blocks.CRT_PSD_DOOR_1.get();
            case CUT_GLASS:
                return Blocks.CRT_PSD_GLASS_1.get();
            case CUT_GLASS_END:
                return Blocks.CRT_PSD_GLASS_END_1.get();
            default:
                return null;
        }
    }

    /** 编码成「种类;属性=值;…」，只记这几种方块真正有的属性。 */
    private static String encode(BlockState state) {
        final StringBuilder builder = new StringBuilder().append(kindOf(state.getBlock()));
        for (Property<?> property : state.getProperties()) {
            append(builder, state, property);
        }
        return builder.toString();
    }

    private static <T extends Comparable<T>> void append(StringBuilder builder, BlockState state, Property<T> property) {
        if (!state.contains(property)) {
            return;
        }
        builder.append(';').append(property.getName()).append('=').append(property.name(state.get(property)));
    }

    private static BlockState decode(String encoded) {
        final String[] parts = encoded.split(";");
        final int kind;
        try {
            kind = Integer.parseInt(parts[0]);
        } catch (NumberFormatException e) {
            return null;
        }
        final Block block = blockForKind(kind);
        if (block == null) {
            return null;
        }
        BlockState state = block.getDefaultState();
        for (int i = 1; i < parts.length; i++) {
            final int split = parts[i].indexOf('=');
            if (split <= 0) {
                continue;
            }
            state = apply(state, parts[i].substring(0, split), parts[i].substring(split + 1));
        }
        return state;
    }

    private static BlockState apply(BlockState state, String key, String value) {
        final Property<?> property = state.getBlock().getStateManager().getProperty(key);
        return property == null ? state : apply(state, value, property);
    }

    private static <T extends Comparable<T>> BlockState apply(BlockState state, String value, Property<T> property) {
        final Optional<T> parsed = property.parse(value);
        return parsed.isPresent() ? state.with(property, parsed.get()) : state;
    }

    public static class BlockEntity extends BlockPSDTop.TileEntityRouteBase {

        private static final String TAG_CUT_COUNT = "cut_count";
        private static final String TAG_CUT_STATE = "cut_state_";

        /** 被剪刀收起的下方方块，下标 0 贴着吊板，按编码保存，跨存档保留。 */
        private final List<String> cutStates = new ArrayList<>();

        public BlockEntity(BlockPos pos, BlockState state) {
            super(BlockEntityTypes.CRT_PSD_TOP_1.get(), pos, state);
        }

        public List<String> getCutStates() {
            return cutStates;
        }

        public void setCutStates(List<String> states) {
            cutStates.clear();
            cutStates.addAll(states);
            markDirty();
        }

        public void clearCutStates() {
            if (!cutStates.isEmpty()) {
                cutStates.clear();
                markDirty();
            }
        }

        @Override
        public void writeCompoundTag(NbtCompound tag) {
            super.writeCompoundTag(tag);
            tag.putInt(TAG_CUT_COUNT, cutStates.size());
            for (int i = 0; i < cutStates.size(); i++) {
                tag.putString(TAG_CUT_STATE + i, cutStates.get(i));
            }
        }

        @Override
        public void readCompoundTag(NbtCompound tag) {
            super.readCompoundTag(tag);
            cutStates.clear();
            final int count = Math.min(PSD_HEIGHT, tag.getInt(TAG_CUT_COUNT));
            for (int i = 0; i < count; i++) {
                cutStates.add(tag.getString(TAG_CUT_STATE + i));
            }
        }
    }
}
