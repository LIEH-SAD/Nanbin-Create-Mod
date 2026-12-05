package com.Nanbin.Registry.RegBlock;

import com.Nanbin.Items.Items;
import com.Nanbin.entity.BlockEntityTypes;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.item.Item;
import net.minecraft.util.math.BlockPos;
import org.mtr.block.BlockPSDAPGDoorBase;
import org.mtr.block.BlockPSDDoor;

/**
 * CRT 第一代高屏蔽门门体（4.1 版，style 0）。
 * <p>
 * 方块实体直接继承 MTR 的 {@link BlockPSDAPGDoorBase.BlockEntityBase} 并传入本模组的 BE 类型，
 * 不用 MTR 的 {@code PSDDoorBlockEntity}（它会把类型硬编码成 MTR 自己的，导致门不 tick）。
 */
public class BlockCRTPSDDoor1 extends BlockPSDDoor {

	public BlockCRTPSDDoor1(AbstractBlock.Settings settings) {
		super(settings, 0);
	}

	@Override
	public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
		return new BlockEntity(pos, state);
	}

	@Override
	public Item asItem() {
		return Items.CRT_PSD_DOOR_1.get();
	}

	public static class BlockEntity extends BlockPSDAPGDoorBase.BlockEntityBase {

		public BlockEntity(BlockPos pos, BlockState state) {
			super(BlockEntityTypes.CRT_PSD_DOOR_1.get(), pos, state);
		}
	}
}
