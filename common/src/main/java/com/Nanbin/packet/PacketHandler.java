package com.Nanbin.packet;

import com.Nanbin.Init;
import com.Nanbin.Registry.RegBlock.BlockBusTicketProcessor;
import com.Nanbin.Registry.RegBlock.BlockCRTAPGDoor2;
import com.Nanbin.Registry.RegBlock.BlockCRTExitSign;
import com.Nanbin.Registry.RegBlock.BlockCRTRailwaySign;
import com.Nanbin.Registry.RegBlock.BlockCRTRailwaySignWall1;
import com.Nanbin.Registry.RegBlock.BlockCRTStationName1;
import com.Nanbin.Registry.RegBlock.BlockCRTStationInfo1;
import com.Nanbin.Registry.RegBlock.BlockCRTStationInfo1Double;
import com.Nanbin.Registry.RegBlock.BlockCRTTransferSign;
import com.Nanbin.Registry.RegBlock.BlockRoadName;
import com.Nanbin.Registry.RegBlock.base.BlockCustomColorBase;
import com.Nanbin.mapping.Registry;
import it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import mtr.data.TicketSystem;
import net.minecraft.item.Items;
import net.minecraft.scoreboard.ScoreboardPlayerScore;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;

public class PacketHandler {
	public static final Identifier PACKET_OPEN_ROAD_NAME = new Identifier("nanbin", "open_road_name");
	public static final Identifier PACKET_UPDATE_ROAD_NAME = new Identifier("nanbin", "update_road_name");
	public static final Identifier PACKET_OPEN_CRT_STATION_NAME = new Identifier("nanbin", "open_crt_station_name");
	public static final Identifier PACKET_UPDATE_CRT_STATION_NAME = new Identifier("nanbin", "update_crt_station_name");
	public static final Identifier PACKET_OPEN_TICKET_MENU = new Identifier("nanbin", "open_ticket_menu");
	public static final Identifier PACKET_UPDATE_TICKET_MENU = new Identifier("nanbin", "update_ticket_menu");
	public static final Identifier PACKET_SYNC_TICKET_BALANCE = new Identifier("nanbin", "sync_ticket_balance");
	public static final Identifier PACKET_OPEN_BUS_TICKET_PROCESSOR = new Identifier("nanbin", "open_bus_ticket_processor");
	public static final Identifier PACKET_UPDATE_BUS_TICKET_PROCESSOR = new Identifier("nanbin", "update_bus_ticket_processor");
	public static final Identifier PACKET_OPEN_STATION_INFO = new Identifier("nanbin", "open_station_info");
	public static final Identifier PACKET_UPDATE_STATION_INFO = new Identifier("nanbin", "update_station_info");
	public static final Identifier PACKET_UPDATE_STATION_INFO_SIGN = new Identifier("nanbin", "update_station_info_sign");
	/** 自定义颜色方块：保存颜色（来源 PacketUpdateCustomColor）。 */
	public static final Identifier PACKET_UPDATE_CUSTOM_COLOR = new Identifier("nanbin", "update_custom_color");
	/** 铁路导视牌：某格独立选择的线路颜色集合（来源 PacketUpdateRouteNameCell）。 */
	public static final Identifier PACKET_UPDATE_ROUTE_NAME_CELL = new Identifier("nanbin", "update_route_name_cell");
	/** 屏蔽门：下一班到站时间（来源 PacketUpdateTrainArrival）。 */
	public static final Identifier PACKET_UPDATE_TRAIN_ARRIVAL = new Identifier("nanbin", "update_train_arrival");
	/** CRT 导视牌自由布局 JSON（来源 PacketUpdateCRTSignLayout）。 */
	public static final Identifier PACKET_UPDATE_CRT_SIGN_LAYOUT = new Identifier("nanbin", "update_crt_sign_layout");
	/** 打开方块实体对应的屏幕（来源 PacketOpenBlockEntityScreen）。 */
	public static final Identifier PACKET_OPEN_BLOCK_ENTITY_SCREEN = new Identifier("nanbin", "open_block_entity_screen");
	/** 打开 CRT 站台/导视牌屏幕（来源 PacketOpenCRTPlatformScreen）。 */
	public static final Identifier PACKET_OPEN_CRT_PLATFORM_SCREEN = new Identifier("nanbin", "open_crt_platform_screen");
	/** 换乘指示牌：保存换乘线路与旋转/位移参数（来源 PacketUpdateCRTTransferSign）。 */
	public static final Identifier PACKET_UPDATE_CRT_TRANSFER_SIGN = new Identifier("nanbin", "update_crt_transfer_sign");
	/** 打开换乘指示牌配置界面（来源 PacketOpenCRTTransferSign）。 */
	public static final Identifier PACKET_OPEN_CRT_TRANSFER_SIGN = new Identifier("nanbin", "open_crt_transfer_sign");
	/** CRT 出口指示牌：保存箭头方向与所选出口列表（来源 PacketUpdateCRTExitSign）。 */
	public static final Identifier PACKET_UPDATE_CRT_EXIT_SIGN = new Identifier("nanbin", "update_crt_exit_sign");
	/** 打开 CRT 出口指示牌配置界面（来源 PacketOpenCRTExitSign）。 */
	public static final Identifier PACKET_OPEN_CRT_EXIT_SIGN = new Identifier("nanbin", "open_crt_exit_sign");

	/** 售票机充值选项：充值金额。 */
	public static final int[] ADD_AMOUNTS = {10, 20, 30, 50, 100, 150, 200, 300};
	/** 售票机充值选项：所需绿宝石数量。 */
	public static final int[] EMERALD_COSTS = {1, 2, 3, 5, 10, 15, 20, 30};

	/** 服务器端注册 C2S 接收器（保存路名数据到方块实体）。 */
	public static void registerServerReceivers() {
		Registry.registerReceiverC2S(PACKET_UPDATE_ROAD_NAME, (server, player, buf) -> {
			final BlockPos pos = buf.readBlockPos();
			final int count = buf.readVarInt();
			final String[] texts = new String[count];
			for (int i = 0; i < count; i++) {
				texts[i] = buf.readString();
			}
			server.execute(() -> {
				if (player.getWorld().getBlockEntity(pos) instanceof BlockRoadName.BlockEntity entity) {
					entity.setTexts(texts);
				}
			});
		});

		Registry.registerReceiverC2S(PACKET_UPDATE_CRT_STATION_NAME, (server, player, buf) -> {
			final BlockPos pos = buf.readBlockPos();
			final long platformId = buf.readLong();
			final String routeNumber = buf.readString();
			server.execute(() -> {
				if (player.getWorld().getBlockEntity(pos) instanceof BlockCRTStationName1.BlockEntity entity) {
					entity.setData(platformId, routeNumber);
				}
			});
		});

		Registry.registerReceiverC2S(PACKET_UPDATE_TICKET_MENU, (server, player, buf) -> {
			final int index = buf.readInt();
			server.execute(() -> {
				if (index < 0 || index >= ADD_AMOUNTS.length) {
					return;
				}
				final World world = player.getWorld();
				TicketSystem.addObjectivesIfMissing(world);
				final ScoreboardPlayerScore score = TicketSystem.getPlayerScore(world, player, TicketSystem.BALANCE_OBJECTIVE);
				if (score != null && player.getInventory().count(Items.EMERALD) >= EMERALD_COSTS[index]) {
					score.setScore(score.getScore() + ADD_AMOUNTS[index]);
					player.getInventory().remove(itemStack -> itemStack.getItem() == Items.EMERALD, EMERALD_COSTS[index], player.getInventory());
				}
				final int balance = score == null ? 0 : score.getScore();
				Registry.sendPacketToClient(player, PACKET_SYNC_TICKET_BALANCE, buf2 -> buf2.writeInt(balance));
			});
		});

		Registry.registerReceiverC2S(PACKET_UPDATE_BUS_TICKET_PROCESSOR, (server, player, buf) -> {
			final BlockPos pos = buf.readBlockPos();
			final int mode = buf.readInt();
			final int amount = buf.readInt();
			server.execute(() -> {
				if (player.getWorld().getBlockEntity(pos) instanceof BlockBusTicketProcessor.BlockEntity entity) {
					entity.setData(mode, amount);
				}
			});
		});

		// 站台信息屏：保存 URL + 所选站台
		Registry.registerReceiverC2S(PACKET_UPDATE_STATION_INFO, (server, player, buf) -> {
			final BlockPos pos = buf.readBlockPos();
			final String url = buf.readString();
			final int count = buf.readVarInt();
			final LongAVLTreeSet selectedIds = new LongAVLTreeSet();
			for (int i = 0; i < count; i++) {
				selectedIds.add(buf.readLong());
			}
			final boolean isFront = buf.readBoolean();
			server.execute(() -> {
				if (player.getWorld().getBlockEntity(pos) instanceof BlockCRTStationInfo1.BlockEntity entity) {
					entity.setUrl(url);
					entity.setSelectedIdsLine(0, selectedIds);
				} else if (player.getWorld().getBlockEntity(pos) instanceof BlockCRTStationInfo1Double.BlockEntity entity) {
					entity.setUrl(isFront, url);
					entity.setSelectedIdsLine(isFront, 0, selectedIds);
				}
			});
		});

		// 站台信息屏：保存 2 行 × 7 格指示牌数据
		Registry.registerReceiverC2S(PACKET_UPDATE_STATION_INFO_SIGN, (server, player, buf) -> {
			final BlockPos pos = buf.readBlockPos();
			final int lineCount = buf.readVarInt();
			final String[][] signIds = new String[lineCount][];
			for (int line = 0; line < lineCount; line++) {
				final int cellCount = buf.readVarInt();
				signIds[line] = new String[cellCount];
				for (int cell = 0; cell < cellCount; cell++) {
					final String signId = buf.readString();
					signIds[line][cell] = signId.isEmpty() ? null : signId;
				}
			}
			final List<LongAVLTreeSet> selectedIds = new ArrayList<>();
			for (int line = 0; line < lineCount; line++) {
				final int idCount = buf.readVarInt();
				final LongAVLTreeSet lineIds = new LongAVLTreeSet();
				for (int i = 0; i < idCount; i++) {
					lineIds.add(buf.readLong());
				}
				selectedIds.add(lineIds);
			}
			final boolean isFront = buf.readBoolean();
			server.execute(() -> {
				if (player.getWorld().getBlockEntity(pos) instanceof BlockCRTStationInfo1.BlockEntity entity) {
					entity.setSignData(signIds, selectedIds);
				} else if (player.getWorld().getBlockEntity(pos) instanceof BlockCRTStationInfo1Double.BlockEntity entity) {
					entity.setSignData(isFront, signIds, selectedIds);
				}
			});
		});

		// 自定义颜色方块：保存颜色
		Registry.registerReceiverC2S(PACKET_UPDATE_CUSTOM_COLOR, (server, player, buf) -> {
			final BlockPos pos = buf.readBlockPos();
			final int color = buf.readInt();
			server.execute(() -> {
				if (player.getWorld().getBlockEntity(pos) instanceof BlockCustomColorBase.BlockEntityBase entity) {
					entity.setData(color);
				}
			});
		});

		// 铁路导视牌：某个格子独立选择的线路颜色集合
		Registry.registerReceiverC2S(PACKET_UPDATE_ROUTE_NAME_CELL, (server, player, buf) -> {
			final BlockPos pos = buf.readBlockPos();
			final int signIndex = buf.readInt();
			final int count = buf.readVarInt();
			final long[] colors = new long[count];
			for (int i = 0; i < count; i++) {
				colors[i] = buf.readLong();
			}
			server.execute(() -> {
				if (player.getWorld().getBlockEntity(pos) instanceof BlockCRTRailwaySign.BlockEntityCRTRailwaySign entity) {
					entity.setCellColors(signIndex, colors);
				}
			});
		});

		// 换乘指示牌：换乘线路 ID 列表 + 旋转角度 + 位移
		Registry.registerReceiverC2S(PACKET_UPDATE_CRT_TRANSFER_SIGN, (server, player, buf) -> {
			final BlockPos pos = buf.readBlockPos();
			final int count = buf.readVarInt();
			final long[] routeIds = new long[count];
			for (int i = 0; i < count; i++) {
				routeIds[i] = buf.readLong();
			}
			final float rotation = buf.readFloat();
			final float offsetX = buf.readFloat();
			final float offsetY = buf.readFloat();
			final float offsetZ = buf.readFloat();
			server.execute(() -> {
				if (player.getWorld().getBlockEntity(pos) instanceof BlockCRTTransferSign.BlockEntity entity) {
					entity.setData(routeIds, rotation, offsetX, offsetY, offsetZ);
				}
			});
		});

		// CRT 出口指示牌：箭头方向 + 翻转标识 + 所选出口名列表
		Registry.registerReceiverC2S(PACKET_UPDATE_CRT_EXIT_SIGN, (server, player, buf) -> {
			final BlockPos pos = buf.readBlockPos();
			final String arrowId = buf.readString();
			final boolean flip = buf.readBoolean();
			final int count = buf.readVarInt();
			final List<String> exitNames = new ArrayList<>(count);
			for (int i = 0; i < count; i++) {
				exitNames.add(buf.readString());
			}
			final BlockCRTExitSign.Arrow arrow = BlockCRTExitSign.Arrow.byId(arrowId);
			server.execute(() -> {
				if (player.getWorld().getBlockEntity(pos) instanceof BlockCRTExitSign.BlockEntity entity) {
					entity.setData(arrow, flip, exitNames);
				}
			});
		});

		// 屏蔽门：下一班到站时间（客户端据此渲染倒计时）
		Registry.registerReceiverC2S(PACKET_UPDATE_TRAIN_ARRIVAL, (server, player, buf) -> {
			final BlockPos pos = buf.readBlockPos();
			final long arrivalTime = buf.readLong();
			server.execute(() -> {
				if (player.getWorld().getBlockEntity(pos) instanceof BlockCRTAPGDoor2.BlockEntity entity) {
					entity.setNextTrainArrivalTime(arrivalTime);
				}
			});
		});

		// CRT 导视牌：自由布局 JSON（旧 signIds 数据继续按 legacy 回退渲染）
		Registry.registerReceiverC2S(PACKET_UPDATE_CRT_SIGN_LAYOUT, (server, player, buf) -> {
			final BlockPos pos = buf.readBlockPos();
			final String layoutJson = buf.readString();
			server.execute(() -> {
				if (player.getWorld().getBlockEntity(pos) instanceof BlockCRTRailwaySign.BlockEntityCRTRailwaySign entity) {
					entity.setSignLayout(layoutJson);
				} else if (player.getWorld().getBlockEntity(pos) instanceof BlockCRTRailwaySignWall1.BlockEntity entity) {
					entity.setSignLayout(layoutJson);
				}
			});
		});
	}

	/** 布局 JSON 长度上限（MTR 包字符串上限 32767，留余量）。 */
	private static final int MAX_LAYOUT_JSON_LENGTH = 30000;

	/** 客户端 → 服务端：保存 CRT 导视牌布局；超长时丢弃并记日志，避免断开连接。 */
	public static void sendUpdateSignLayout(BlockPos pos, String layoutJson) {
		final String json = layoutJson == null ? "" : layoutJson;
		if (json.length() > MAX_LAYOUT_JSON_LENGTH) {
			Init.LOGGER.warn("CRT sign layout at {} is too long ({} chars), not sent", pos, json.length());
			return;
		}
		Registry.sendPacketToServer(PACKET_UPDATE_CRT_SIGN_LAYOUT, buf -> {
			buf.writeBlockPos(pos);
			buf.writeString(json);
		});
	}
}
