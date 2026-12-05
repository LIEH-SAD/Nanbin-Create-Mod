package com.Nanbin.Registry.RegBlock;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.mtr.block.BlockPSDTop;
import net.minecraft.world.WorldView;
import net.minecraft.world.tick.ScheduledTickView;
import net.minecraft.util.math.random.Random;

/** Bridges the neighbor-update signature used by this Minecraft version. */
abstract class CRTPSDTopVersioned extends BlockPSDTop {
	CRTPSDTopVersioned(Settings settings) {
		super(settings);
	}

	@Override
	protected BlockState getStateForNeighborUpdate(BlockState state, WorldView world, ScheduledTickView ticks, BlockPos pos, Direction direction,
			BlockPos neighborPos, BlockState neighbor, Random random) {
		return BlockCRTPSDTop1.getCutKind(state) != BlockCRTPSDTop1.CUT_NONE
				? state : super.getStateForNeighborUpdate(state, world, ticks, pos, direction, neighborPos, neighbor, random);
	}
}
