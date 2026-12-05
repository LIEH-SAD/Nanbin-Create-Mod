package com.Nanbin.Registry.RegBlock;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import org.mtr.block.BlockPSDTop;
import net.minecraft.world.WorldAccess;

/** Bridges the neighbor-update signature used by this Minecraft version. */
abstract class CRTPSDTopVersioned extends BlockPSDTop {
	CRTPSDTopVersioned(Settings settings) {
		super(settings);
	}

	@Override
	protected BlockState getStateForNeighborUpdate(BlockState state, Direction direction, BlockState neighbor,
			WorldAccess world, BlockPos pos, BlockPos neighborPos) {
		return BlockCRTPSDTop1.getCutKind(state) != BlockCRTPSDTop1.CUT_NONE
				? state : super.getStateForNeighborUpdate(state, direction, neighbor, world, pos, neighborPos);
	}
}
