package com.Nanbin.packet;

import com.Nanbin.Init;
import com.Nanbin.mapping.Registry;
import net.minecraft.util.math.BlockPos;
import org.mtr.core.data.Position;
import org.mtr.core.data.Station;
import org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArraySet;
import org.mtr.client.MinecraftClientData;
import org.mtr.MTRClient;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 网络包的客户端落地逻辑。
 * <p>
 * 4.1 适配：{@code org.mtr.mod.InitClient.findStation/findClosePlatform} → {@link MTRClient}；
 * {@code org.mtr.mod.client.MinecraftClientData} → {@code org.mtr.client.MinecraftClientData}；
 * {@code org.mtr.mod.screen.*} → {@code org.mtr.screen.*}；
 * 4.0 的 {@code ScreenExtension} 包装层在 4.1 被删掉了，界面统一改成原版 {@code Screen}。
 * <p>
 * <b>关于 4.0 的 {@code RailwaySignScreenMixin}（未移植，原因如下）：</b>
 * 那个 mixin 往 MTR 自己的 {@code org.mtr.mod.screen.RailwaySignScreen} 里注入
 * 复制/粘贴/清空/撤销、JS 样式选择、线路/车站选择器等功能，依赖它的字段
 * （{@code editingIndex}/{@code buttonsEdit}/{@code buttonsSelection}/{@code buttonClear}/
 * {@code routesForList}）与方法（{@code edit}/{@code setNewSignId}/{@code init2}）。
 * MTR 4.1 把这个界面<b>整个重写</b>成 elementa（{@code WindowBase} + {@code SignPreviewComponent} +
 * {@code SignButtonsComponent}），类变成 {@code final}，上面那些字段与方法一个都不存在，
 * 注入点已无处可挂，因此无法照搬。
 * <p>
 * 4.1 下的等效能力分布为：
 * <ul>
 *     <li>普通 / CRT 铁路告示牌：由 MTR 4.1 自己的新界面负责（搜索、预览、逐格配色、
 *     出口/站台/线路/车站选择器都是它的原生能力），见 {@link #openBlockEntityScreen}；</li>
 *     <li>CRT 站台信息屏这类多行指示牌：由本项目的
 *     {@link com.Nanbin.client.Screen.RailwaySignDoubleScreen} 负责，
 *     复制/粘贴/清空/撤销与 JS 样式选择都保留在那里。</li>
 * </ul>
 */
public final class ClientPacketHelper {

	private ClientPacketHelper() {
	}

	public static void openBlockEntityScreen(BlockPos blockPos) {
		openRailwaySignScreen(blockPos);
	}

	/**
	 * 打开方块实体对应的界面。
	 * <p>
	 * 4.0 是打开 MTR 自己的 {@code RailwaySignScreen}（再由 mixin 加料）；4.1 里 MTR 的
	 * {@link org.mtr.packet.ClientPacketHelper#openBlockEntityScreen} 已经按方块实体类型分派好了
	 * （告示牌 → 新的导向标志界面，PIDS → PIDS 配置界面……）。
	 * <p>
	 * 但 CRT 告示牌用自己那套界面（{@link com.Nanbin.signeditor.RailwaySignEditorScreen}），
	 * 原因见类注释：MTR 4.1 把自己的 {@code RailwaySignScreen} 写成 {@code final} 的 elementa 界面，
	 * 4.0 那个往里面注入复制/粘贴/清空/撤销、JS 样式、CRT 专属数据选择的 mixin 已经无处可挂。
	 * 其余告示牌继续交给 MTR。
	 */
	public static void openRailwaySignScreen(BlockPos blockPos) {
		final net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
		if (client != null && client.player != null && client.world != null) {
			// ── 防「自己反复弹出」的两道闸（1.21.1 实测问题） ──────────────
			// 编辑器已开着：服务器再发一次开屏包时不要叠加出第二层界面，
			// 否则关掉一层后露出另一层，看起来就是「关不掉 / 自动重开」。
			if (client.currentScreen instanceof com.Nanbin.client.Screen.CRTSignEditorScreen) {
				return;
			}
			// 刚在同一块牌上关过界面：短时间内忽略重开请求。
			// 根因是原版「使用键」的松键事件被打开中的界面吞掉，关闭后 doItemUse 仍按
			// 「键按下」继续触发右键 → 服务端再发一次开屏包 → 立刻又打开。
			if (lastClosedPos != null && lastClosedPos.equals(blockPos)
					&& System.currentTimeMillis() - lastClosedAt < REOPEN_GUARD_MS) {
				return;
			}
			// 只允许「玩家就在方块旁边」时打开：即便收到残留/异常包，也不会在远处或进入世界时弹窗
			if (client.player.getBlockPos().getManhattanDistance(blockPos) > 8) {
				Init.LOGGER.warn("Ignoring CRT sign editor open for far block {} (player at {})", blockPos.toShortString(), client.player.getBlockPos().toShortString());
				return;
			}
			final net.minecraft.block.entity.BlockEntity blockEntity = client.world.getBlockEntity(blockPos);

			// 墙挂牌：整条牌从左端方块定位，数据存左端实体，格数 = 方块数 × 每块格数
			if (blockEntity instanceof com.Nanbin.Registry.RegBlock.BlockCRTRailwaySignWall1.BlockEntity) {
				final net.minecraft.block.BlockState state = client.world.getBlockState(blockPos);
				final BlockPos start = com.Nanbin.Registry.RegBlock.BlockCRTRailwaySignWall1.findStart(client.world, blockPos, state);
				final net.minecraft.block.entity.BlockEntity startEntity = client.world.getBlockEntity(start);
				final String layoutJson = startEntity instanceof com.Nanbin.Registry.RegBlock.BlockCRTRailwaySignWall1.BlockEntity wallSign
						? wallSign.getSignLayout() : "";
				final int cells = Math.max(1, com.Nanbin.Registry.RegBlock.BlockCRTRailwaySignWall1.collectRun(client.world, start).size()
						* com.Nanbin.Registry.RegBlock.BlockCRTRailwaySignWall1.CELLS_PER_BLOCK);
				logOpen("wall", start, cells);
				// 4.1：完整参考移植的编辑器（三栏 + 元素/预设 tab + 画布拖拽 + 属性面板 + JSON 屏幕）
				final com.Nanbin.Registry.RegBlock.BlockCRTRailwaySignWall1.BlockEntity wallEntity =
						startEntity instanceof com.Nanbin.Registry.RegBlock.BlockCRTRailwaySignWall1.BlockEntity found ? found : null;
				openLayoutEditor(start, layoutJson,
						wallEntity == null ? null : wallEntity.getSignIds(),
						wallEntity == null ? null : wallEntity.getSelectedIds());
				return;
			}

			// CRT 铁路告示牌：格数 = 方块 length，布局存在自己的方块实体里
			if (blockEntity instanceof com.Nanbin.Registry.RegBlock.BlockCRTRailwaySign.BlockEntityCRTRailwaySign signEntity
					&& client.world.getBlockState(blockPos).getBlock() instanceof org.mtr.block.BlockRailwaySign railwaySign) {
				logOpen("railway_sign", blockPos, railwaySign.length);
				// 铁路牌的 selectedIds 是「逐格」数组，旧档转换需要合并成一份选择集
				final org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongAVLTreeSet merged = new org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongAVLTreeSet();
				final org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongAVLTreeSet[] perCell = signEntity.getSelectedIds();
				if (perCell != null) {
					for (final org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongAVLTreeSet cell : perCell) {
						if (cell != null) {
							merged.addAll(cell);
						}
					}
				}
				openLayoutEditor(blockPos, signEntity.getSignLayout(), signEntity.getSignIds(), merged);
				return;
			}
		}
		org.mtr.packet.ClientPacketHelper.openBlockEntityScreen(blockPos);
	}

	/**
	 * 打开 4.1 的完整布局编辑器（{@link com.Nanbin.client.Screen.CRTSignEditorScreen}）。
	 *
	 * <p>旧存档没有 {@code crt_sign_layout} 时，用 {@code signIds} + {@code selectedIds}
	 * 通过 {@link com.Nanbin.client.CRTRailwaySignEditor.legacy.CRTSignLegacyImporter} 转一份布局；
	 * 转换结果同时作为保存基线，所以「只打开看一眼、不做任何编辑」不会把旧牌写回成布局模式。</p>
	 *
	 * @param signPos      牌面起始方块
	 * @param layoutJson   方块实体里的布局 JSON（可为空）
	 * @param signIds      旧格数据的标志 id（可为 null）
	 * @param selectedIds  旧格数据的数据选择（可为 null）
	 */
	private static void openLayoutEditor(BlockPos signPos, String layoutJson, String[] signIds,
			org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongAVLTreeSet selectedIds) {
		final com.Nanbin.signage.crt.CRTSignLayout parsed = com.Nanbin.signage.crt.CRTSignLayout.fromJson(layoutJson);
		final com.Nanbin.signage.crt.CRTSignLayout layout = parsed != null ? parsed
				: com.Nanbin.client.CRTRailwaySignEditor.legacy.CRTSignLegacyImporter.convert(signIds, selectedIds, null);
		// 基线：原本就有布局 → 原 JSON；旧档转换而来 → 转换结果（避免「只看一眼」触发回写）
		final String baseline = parsed != null ? layoutJson : layout.toJson();
		final com.Nanbin.client.CRTRailwaySignEditor.editor.CRTSignEditorHostImpl host =
				new com.Nanbin.client.CRTRailwaySignEditor.editor.CRTSignEditorHostImpl(signPos, baseline);
		layout.normalizeGeometry(host.getSignCells());
		final net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
		openScreen(new com.Nanbin.client.Screen.CRTSignEditorScreen(client == null ? null : client.currentScreen,
				signPos, layout, host.getResolver(), host));
	}

	/** CRT 铁路告示牌：数据直接改方块实体里的活数组，保存时整块发回服务端。 */
	private static void openRailwaySignEditor(net.minecraft.client.gui.screen.Screen parent, BlockPos blockPos, com.Nanbin.Registry.RegBlock.BlockCRTRailwaySign.BlockEntityCRTRailwaySign entity) {
		final String[] signIdArray = entity.getSignIds();
		if (signIdArray == null || signIdArray.length == 0) {
			return;
		}
		// signIds 是活引用，界面直接改它；selectedIds 逐格，原样交给界面（逐格配色要保住）
		final String[][] signIds = new String[][]{signIdArray};
		final List<LongAVLTreeSet> selectedIds = new ArrayList<>(Arrays.asList(entity.getSelectedIds()));
		com.Nanbin.mapping.PlatformHolder.get().openRailwaySignEditor(parent, blockPos, signIdArray.length, signIds, selectedIds, entity.getRouteNumbers(), () ->
				Registry.sendPacketToServer(new org.mtr.packet.PacketUpdateRailwaySignConfig(blockPos, selectedIds.toArray(new LongAVLTreeSet[0]), signIds[0])));
	}


	/**
	 * 记录编辑器打开来源。若日志里在没有交互的情况下出现这一行，
	 * 看 caller= 后面的三帧即可定位是谁在发打开包。
	 */
	/** 关闭界面后的重开封禁时长（毫秒）：足够覆盖原版「使用键」的重复触发节奏，又不会影响正常再次右键。 */
	private static final long REOPEN_GUARD_MS = 450L;
	/** 最近关闭编辑器的方块位置与时刻。 */
	@Nullable
	private static BlockPos lastClosedPos;
	private static long lastClosedAt;

	/**
	 * 由编辑器在 {@code close()} 里调用：记下关闭位置，并复位原版的「使用」键状态。
	 *
	 * <p><b>为什么要复位按键：</b>界面打开期间原版不会更新按键绑定，玩家松手时的
	 * key-up 事件被界面吞掉，{@code GameOptions.useKey} 会一直停留在「按下」状态；
	 * 界面一关，{@code MinecraftClient.doItemUse()} 立刻又判定为右键，
	 * 服务端收到新的交互 → 再发一次开屏包 → 编辑器瞬间重开（实测 13s / 23s 间隔即界面停留时长）。</p>
	 *
	 * @param signPos 刚关闭的那块牌（可为 null）
	 */
	public static void notifyEditorClosed(@Nullable BlockPos signPos) {
		lastClosedPos = signPos == null ? null : signPos.toImmutable();
		lastClosedAt = System.currentTimeMillis();
		try {
			final net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
			if (client != null) {
				client.options.useKey.setPressed(false);
			}
		} catch (Exception ignored) {
		}
	}

	private static void logOpen(String kind, BlockPos blockPos, int cells) {
		try {
			final StackTraceElement[] stack = new Throwable().getStackTrace();
			final StringBuilder caller = new StringBuilder();
			for (int i = 2; i < Math.min(stack.length, 5); i++) {
				if (caller.length() > 0) {
					caller.append(" <- ");
				}
				caller.append(stack[i].getClassName()).append('.').append(stack[i].getMethodName());
			}
			Init.LOGGER.info("Opening CRT sign editor ({}) at {} cells={} caller={}", kind, blockPos.toShortString(), cells, caller);
		} catch (Throwable ignored) {
		}
	}

	public static void openRoadNameScreen(BlockPos blockPos, String[] texts) {
		openScreen(new com.Nanbin.client.Screen.RoadNameScreen(blockPos, texts));
	}

	public static void openTicketMachineScreen(int balance) {
		openScreen(new com.Nanbin.client.Screen.TicketMachineScreen(balance));
	}

	public static void openBusTicketProcessorScreen(BlockPos blockPos, int mode, int amount) {
		openScreen(new com.Nanbin.client.Screen.BusTicketProcessorScreen(blockPos, mode, amount));
	}

	public static void syncTicketMachineBalance(int balance) {
		final net.minecraft.client.gui.screen.Screen screen = net.minecraft.client.MinecraftClient.getInstance().currentScreen;
		if (screen instanceof com.Nanbin.client.Screen.TicketMachineScreen ticketMachineScreen) {
			ticketMachineScreen.updateBalance(balance);
		}
	}

	public static void saveRoadNameScreen(BlockPos blockPos, String[] texts) {
		Registry.sendPacketToServer(new PacketUpdateRoadNameData(blockPos, texts));
	}

	public static void openStationInfoScreen(BlockPos blockPos, String url, boolean isFront) {
		openScreen(new com.Nanbin.client.Screen.StationInfoScreen(blockPos, url, isFront));
	}

	public static void saveStationInfoScreen(BlockPos blockPos, String url, LongAVLTreeSet selectedIds, boolean isFront) {
		Registry.sendPacketToServer(new PacketUpdateStationInfoData(blockPos, url, selectedIds, isFront));
	}

	/**
	 * 打开站台选择界面。
	 * <p>
	 * 直接用 MTR 自带的 {@link org.mtr.screen.PlatformListSelectorScreen}（用法与 MTR 自己的
	 * {@code PIDSConfigScreen.openPlatformFilter} 完全一致），不再用本项目自建的
	 * {@code DashboardListSelectorScreen}：MTR 那个自带搜索、按线路分组与多选，外观和操作也与其他
	 * MTR 界面统一。
	 * <p>
	 * 站台候选来源也照抄 MTR：先取方块所在站的全部站台，取不到再按 {@code (pos.below(4), 5)}
	 * 找附近的站台。选完后由 {@link LegacyScreenWindow} 记录的上一屏自动返回父界面。
	 */
	public static void openPlatformSelectionScreen(BlockPos blockPos, LongAVLTreeSet selectedIds, Object parentScreen) {
		final ObjectArraySet<org.mtr.core.data.Platform> availablePlatforms = new ObjectArraySet<>();
		final Station station = MTRClient.findStation(blockPos);
		if (station != null) {
			availablePlatforms.addAll(station.savedRails);
		} else {
			MTRClient.findClosePlatform(blockPos.down(4), 5, availablePlatforms::add);
		}
		if (availablePlatforms.isEmpty()) {
			// 附近仍无可识别站台时，退回「最近的站」的站台列表（4.0 的 findStationForSelection 语义）
			final Station fallback = findStationForSelection(blockPos);
			if (fallback != null) {
				availablePlatforms.addAll(fallback.savedRails);
			}
		}

		final net.minecraft.client.gui.screen.Screen parent = parentScreen instanceof net.minecraft.client.gui.screen.Screen screen ? screen : null;
		final org.mtr.screen.PlatformListSelectorScreen selector = new org.mtr.screen.PlatformListSelectorScreen(platforms -> {
			selectedIds.clear();
			for (final org.mtr.core.data.Platform platform : platforms) {
				selectedIds.add(platform.getId());
			}
		}, new com.Nanbin.client.Screen.MtrSignSelectors.ParentWindow(parent));
		selector.setAvailableList(availablePlatforms);
		availablePlatforms.forEach(platform -> {
			if (selectedIds.contains(platform.getId())) {
				selector.selectData(platform);
			}
		});
		// MTR 的 elementa 界面最终也继承原版 Screen（WindowScreen → UScreen → Screen），
		// 所以直接用原版 setScreen 即可 —— 不需要碰 UMinecraft：
		// 那个类在两端包名不同（Fabric 是 gg.essential.*，NeoForge 被重定位成 org.mtr.libraries.gg.essential.*）。
		openScreen(selector);
	}

	/** 优先精确匹配方块所在站区域；其次找最近的站台所属站；最后取全图最近的站。 */
	private static Station findStationForSelection(BlockPos blockPos) {
		final Station exact = MTRClient.findStation(blockPos);
		if (exact != null) {
			return exact;
		}
		final Station[] closeStation = {null};
		MTRClient.findClosePlatform(blockPos, 256, platform -> closeStation[0] = platform.area);
		if (closeStation[0] != null) {
			return closeStation[0];
		}
		final Position position = org.mtr.MTR.blockPosToPosition(blockPos);
		Station nearest = null;
		long nearestDistance = Long.MAX_VALUE;
		for (final Station station : MinecraftClientData.getInstance().stations) {
			final long distance = station.getCenter().manhattanDistance(position);
			if (distance < nearestDistance) {
				nearestDistance = distance;
				nearest = station;
			}
		}
		return nearest;
	}

	/** 打开 StationInfo 专用的多行指示牌编辑器（2 行 × 7 格）。 */
	public static void openRailwaySignDoubleScreen(BlockPos blockPos, boolean isFront) {
		final net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
		if (client == null || client.world == null) {
			return;
		}

		final int lines;
		final int length;
		final String[][] signIds;
		final List<LongAVLTreeSet> selectedIds;
		boolean hasData = false;

		final net.minecraft.block.entity.BlockEntity blockEntity = client.world.getBlockEntity(blockPos);
		if (blockEntity instanceof com.Nanbin.Registry.RegBlock.BlockCRTStationInfoBase.BlockEntityBase entity) {
			lines = com.Nanbin.Registry.RegBlock.BlockCRTStationInfoBase.BlockEntityBase.SIGN_LINES;
			length = com.Nanbin.Registry.RegBlock.BlockCRTStationInfoBase.BlockEntityBase.SIGN_LENGTH;
			signIds = entity.getSignIds(isFront);
			selectedIds = entity.getSelectedIds(isFront);
			hasData = true;
		} else {
			lines = com.Nanbin.Registry.RegBlock.BlockCRTStationInfoBase.BlockEntityBase.SIGN_LINES;
			length = com.Nanbin.Registry.RegBlock.BlockCRTStationInfoBase.BlockEntityBase.SIGN_LENGTH;
			signIds = new String[lines][length];
			selectedIds = new ArrayList<>();
			for (int i = 0; i < lines; i++) {
				selectedIds.add(new LongAVLTreeSet());
			}
		}

		// signIds / selectedIds 都是方块实体里的活引用，界面直接改它们，保存时整块发回服务端
		// parent 用当前界面，这样关掉编辑器能回到站台信息屏
		// 线路编号（供预览里的「线路色竖条 + 编号」用）按行传：双层屏的两行共用整块的编号表
		final String[][] routeNumbers = new String[lines][];
		final String[] flatRouteNumbers = blockEntity instanceof com.Nanbin.Registry.RegBlock.BlockCRTStationInfoBase.BlockEntityBase stationInfoEntity
				? stationInfoEntity.getRouteNumbers(isFront) : new String[0];
		for (int i = 0; i < lines; i++) {
			routeNumbers[i] = flatRouteNumbers;
		}
		com.Nanbin.mapping.PlatformHolder.get().openSignEditor(client.currentScreen, blockPos, lines, length, signIds, selectedIds, routeNumbers, hasData,
				() -> Registry.sendPacketToServer(new PacketUpdateStationInfoSignData(blockPos, signIds, selectedIds, isFront)));
	}

	/** 打开一个已经建好的原版界面（供界面之间跳转使用）。 */
	public static void openScreen(net.minecraft.client.gui.screen.Screen screen) {
		final net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
		if (client != null) {
			client.setScreen(screen);
		}
	}
}
