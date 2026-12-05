package com.Nanbin.packet;

import com.Nanbin.Registry.RegBlock.BlockCRTRailwaySignWall1;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.util.math.BlockPos;
import org.mtr.packet.PacketBufferReceiver;
import org.mtr.packet.PacketBufferSender;
import org.mtr.packet.PacketHandler;

/**
 * C2S：保存 CRT 导视牌的自定义布局 JSON（铁路牌 / 墙挂牌 / 站台信息屏共用）。
 * 服务端写入对应方块实体并同步给客户端。
 */
public final class PacketUpdateCRTSignLayout extends PacketHandler {

	private final BlockPos blockPos;
	private final String layoutJson;

	public PacketUpdateCRTSignLayout(PacketBufferReceiver packetBufferReceiver) {
		this.blockPos = BlockPos.fromLong(packetBufferReceiver.readLong());
		this.layoutJson = packetBufferReceiver.readString();
	}

	public PacketUpdateCRTSignLayout(BlockPos blockPos, String layoutJson) {
		this.blockPos = blockPos;
		this.layoutJson = layoutJson == null ? "" : layoutJson;
	}

	@Override
	public void write(PacketBufferSender packetBufferSender) {
		packetBufferSender.writeLong(blockPos.asLong());
		packetBufferSender.writeString(layoutJson);
	}

	@Override
	public void runServer(MinecraftServer minecraftServer, ServerPlayerEntity serverPlayerEntity) {
		final BlockEntity blockEntity = serverPlayerEntity.getEntityWorld().getBlockEntity(blockPos);
		if (blockEntity instanceof BlockCRTRailwaySignWall1.BlockEntity wallSign) {
			wallSign.setSignLayout(layoutJson);
		} else if (blockEntity instanceof com.Nanbin.Registry.RegBlock.BlockCRTRailwaySign.BlockEntityCRTRailwaySign railwaySign) {
			railwaySign.setSignLayout(layoutJson);
		}
	}
}
