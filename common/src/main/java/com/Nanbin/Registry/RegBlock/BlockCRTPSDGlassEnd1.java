package com.Nanbin.Registry.RegBlock;

import com.Nanbin.Items.Items;
import net.minecraft.block.AbstractBlock;
import net.minecraft.item.Item;
import org.mtr.block.BlockPSDGlassEnd;

/** CRT 第一代高屏蔽门端玻璃（4.1 版，style 0）。 */
public class BlockCRTPSDGlassEnd1 extends BlockPSDGlassEnd {

	public BlockCRTPSDGlassEnd1(AbstractBlock.Settings settings) {
		super(settings, 0);
	}

	@Override
	public Item asItem() {
		return Items.CRT_PSD_GLASS_END_1.get();
	}
}
