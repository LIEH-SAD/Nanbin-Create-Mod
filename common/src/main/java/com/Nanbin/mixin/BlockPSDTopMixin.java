package com.Nanbin.mixin;

import com.Nanbin.Blocks.Blocks;
import mtr.block.BlockPSDTop;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 普通轿厢屏蔽门（ordinary_psd_cab_door）上方自动生成的 MTR psd_top 交互适配：
 * 让剪刀切换 persistent 时，把下方这块普通门视同 MTR 的 PSD 玻璃，
 * 在 NONE（默认，动态线路图）与 ROUTE（PSD_GLASS 的固定类型）之间切换。
 */
@Mixin(value = BlockPSDTop.class, remap = false)
public abstract class BlockPSDTopMixin {

    @Inject(method = "setState", at = @At("HEAD"), cancellable = true)
    private void nanbin$setPersistentForOrdinaryDoor(World world, BlockPos pos, boolean shouldBePersistent, CallbackInfo ci) {
        if (world.getBlockState(pos.down()).getBlock() == Blocks.ORDINARY_PSD_CAB_DOOR.get()) {
            final BlockState state = world.getBlockState(pos);
            world.setBlockState(pos, state.with(BlockPSDTop.PERSISTENT,
                    shouldBePersistent ? BlockPSDTop.EnumPersistent.ROUTE : BlockPSDTop.EnumPersistent.NONE));
            ci.cancel();
        }
    }
}
