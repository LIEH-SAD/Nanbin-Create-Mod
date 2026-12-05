package com.Nanbin.Registry.RegItem;

import com.Nanbin.Blocks.Blocks;
import com.Nanbin.mapping.ItemExtension;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.state.property.Properties;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;
import org.mtr.block.BlockPSDDoor;
import org.mtr.block.BlockPSDGlass;
import org.mtr.block.BlockPSDGlassEnd;
import org.mtr.block.BlockPSDTop;
import org.mtr.block.IBlock;
import org.mtr.generated.lang.TranslationProvider;

import java.util.List;

import static org.mtr.item.ItemPSDAPGBase.blocksNotReplaceable;

/**
 * CRT 第一代高屏蔽门系列物品（门 / 玻璃 / 端玻璃），放置时高 3 格：门体 2 格 + 顶部吊板 1 格。
 * 吊板放下后用 MTR 的 {@link BlockPSDTop#getActualState} 刷成正确的悬空/朝向状态。
 */
public class ItemCRTPSD extends ItemExtension implements IBlock {

	private static final int VERTICAL_BLOCKS = 2;
	private static final int PSD_HEIGHT = VERTICAL_BLOCKS + 1;
	private static final int DOOR_WIDTH = 2;

	private final Block block;
	private final boolean isDoor;

	public ItemCRTPSD(Block block, Item.Settings settings, boolean isDoor) {
		super(settings);
		this.block = block;
		this.isDoor = isDoor;
	}

	@Override
	public ActionResult useOnBlock2(ItemUsageContext context) {
		final int horizontalBlocks = isDoor ? DOOR_WIDTH : 1;
		if (blocksNotReplaceable(context, horizontalBlocks, PSD_HEIGHT, block)) {
			return ActionResult.FAIL;
		}

		final World world = context.getWorld();
		final Direction playerFacing = context.getHorizontalPlayerFacing();
		final BlockPos pos = context.getBlockPos().offset(context.getSide());

		for (int x = 0; x < horizontalBlocks; x++) {
			final BlockPos horizontalPos = pos.offset(playerFacing.rotateYClockwise(), x);
			for (int y = 0; y < VERTICAL_BLOCKS; y++) {
				BlockState state = block.getDefaultState()
						.with(Properties.HORIZONTAL_FACING, playerFacing)
						.with(IBlock.HALF, y == 0 ? IBlock.DoubleBlockHalf.LOWER : IBlock.DoubleBlockHalf.UPPER);
				if (isDoor) {
					state = state.with(IBlock.SIDE, x == 0 ? IBlock.EnumSide.LEFT : IBlock.EnumSide.RIGHT);
				} else {
					state = state.with(IBlock.SIDE_EXTENDED, IBlock.EnumSide.SINGLE);
				}
				world.setBlockState(horizontalPos.up(y), state);
			}
			placeTop(world, horizontalPos.up(VERTICAL_BLOCKS), playerFacing);
		}

		context.getStack().decrement(1);
		return ActionResult.SUCCESS;
	}

	private static void placeTop(World world, BlockPos topPos, Direction playerFacing) {
		world.setBlockState(topPos, Blocks.CRT_PSD_TOP_1.get().getDefaultState()
				.with(Properties.HORIZONTAL_FACING, playerFacing));
		world.setBlockState(topPos, BlockPSDTop.getActualState(world, topPos));
	}

	@Override
	public void addTooltips(ItemStack stack, Item.TooltipContext context, List<Text> tooltip, TooltipType type) {
		if (block instanceof BlockPSDDoor) {
			tooltip.add(TranslationProvider.TOOLTIP_MTR_PSD_APG_DOOR.getMutableText().formatted(Formatting.GRAY));
		} else if (block instanceof BlockPSDGlassEnd) {
			tooltip.add(TranslationProvider.TOOLTIP_MTR_PSD_APG_GLASS_END.getMutableText().formatted(Formatting.GRAY));
		} else if (block instanceof BlockPSDGlass) {
			tooltip.add(TranslationProvider.TOOLTIP_MTR_PSD_APG_GLASS.getMutableText().formatted(Formatting.GRAY));
		}
	}
}
