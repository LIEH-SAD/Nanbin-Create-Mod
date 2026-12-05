package com.Nanbin.client.CRTRailwaySignEditor.editor;

import com.Nanbin.Registry.RegBlock.BlockCRTRailwaySignWall1;
import com.Nanbin.client.CRTRailwaySignEditor.render.CRTSignDataResolver;
import com.Nanbin.client.Screen.MtrSignSelectors;
import com.Nanbin.mapping.MtrData;
import com.Nanbin.mapping.Registry;
import com.Nanbin.packet.PacketUpdateCRTSignLayout;
import com.Nanbin.signage.crt.CRTSignElement;
import com.Nanbin.signage.crt.CRTSignLayout;
import org.mtr.block.BlockRailwaySign;
import org.mtr.block.IBlock;
import org.mtr.client.CustomResourceLoader;
import org.mtr.core.data.Station;
import org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import org.mtr.libraries.it.unimi.dsi.fastutil.objects.ObjectArrayList;
import org.mtr.resource.SignResource;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.state.property.Properties;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.World;

import org.jetbrains.annotations.Nullable;

/**
 * {@link CRTSignEditorHost} 的 4.1 实现：保存布局走 {@link PacketUpdateCRTSignLayout}
 * （写方块实体的 {@code crt_sign_layout} NBT 并 S2C 同步），选择列表走
 * {@link MtrSignSelectors}（MTR 4.1 的各数据类型选择屏）。
 *
 * <p><b>与 1.20.1 实现的差异（逐条）：</b></p>
 * <ul>
 *   <li>1.20.1 用 {@code mtr.data.DataConverter} 造 {@code NameColorDataBase} 列表 +
 *       {@code DashboardListSelectorScreen}；4.1 两者都不存在 → 改为
 *       {@link MtrSignSelectors#open(Screen, MtrSignSelectors.DataType, BlockPos, LongAVLTreeSet, boolean, Runnable)}，
 *       选择结果直接落在 {@code LongAVLTreeSet} 里（数据类型 → 绑定的映射见 {@link #dataType}）。</li>
 *   <li>1.20.1 用 {@code ClientData.DATA_CACHE.requestStationIdToPlatforms / getAllRoutesIncludingConnectingStations}
 *       等缓存接口构造列表；4.1 的等价数据入口是 {@code SignResource.getRoutesForRailwaySign /
 *       getStations / getStationExits / getPlatforms(signPos)}，由选择器内部自己调用。</li>
 *   <li>1.20.1 的保存走 {@code PacketHandler.sendUpdateSignLayout}；4.1 的等价数据包是
 *       {@link PacketUpdateCRTSignLayout}（同名 NBT 键 {@code crt_sign_layout}）。</li>
 *   <li>1.20.1 的 {@code ClientPacketHelper.findStationForSelection} 在 4.1 是 private →
 *       改用 {@code SignResource.getStations(signPos)} 取「该牌所属车站」作为出口目的地上下文。</li>
 * </ul>
 */
public final class CRTSignEditorHostImpl implements CRTSignEditorHost {

	private final BlockPos signPos;
	private final CRTSignDataResolver resolver;
	private String lastSavedJson = "";

	@Override
	public BlockPos getSignPos() {
		return signPos;
	}

	@Override
	public int getSignCells() {
		try {
			final World world = MinecraftClient.getInstance().world;
			if (world == null) {
				return 0;
			}
			final BlockState state = world.getBlockState(signPos);
			if (state.getBlock() instanceof BlockRailwaySign railwaySign) {
				return railwaySign.length;
			}
			if (state.getBlock() instanceof BlockCRTRailwaySignWall1) {
				final java.util.List<BlockPos> run = BlockCRTRailwaySignWall1.collectRun(world, signPos);
				return Math.max(1, run.size() * BlockCRTRailwaySignWall1.CELLS_PER_BLOCK);
			}
		} catch (Exception ignored) {
		}
		return 0;
	}

	@Override
	public Direction getFacing() {
		try {
			final World world = MinecraftClient.getInstance().world;
			if (world != null) {
				final BlockState state = world.getBlockState(signPos);
				if (state.getBlock() instanceof BlockRailwaySign) {
					return IBlock.getStatePropertySafe(state, Properties.HORIZONTAL_FACING);
				}
			}
		} catch (Exception ignored) {
		}
		return Direction.NORTH;
	}

	/**
	 * @param signPos 保存布局的目标方块位置（铁路牌 = 牌端；墙挂牌 = 整条牌的起始方块）
	 */
	public CRTSignEditorHostImpl(BlockPos signPos) {
		this(signPos, "");
	}

	/**
	 * @param baselineJson 打开编辑器时的布局 JSON 基线；界面关闭时若内容与基线相同则不回写，
	 *                     避免「旧存档只是打开看一眼」就把它转成布局模式
	 */
	public CRTSignEditorHostImpl(BlockPos signPos, String baselineJson) {
		this.signPos = signPos;
		this.lastSavedJson = baselineJson == null ? "" : baselineJson;
		// 出口目的地只在该牌所属车站的数据里查；取不到车站时解析器回退到「只有编号」
		this.resolver = new CRTSignDataResolver(null, stationAt(signPos));
	}

	/** 该牌所属车站（4.1：SignResource.getStations 的等价物，替代 3.6.3 的 findStationForSelection）。 */
	@Nullable
	private static Station stationAt(BlockPos pos) {
		try {
			final ObjectArrayList<Station> stations = SignResource.getStations(pos);
			return stations.isEmpty() ? null : stations.get(0);
		} catch (Exception ignored) {
			return null;
		}
	}

	@Override
	public void save(CRTSignLayout layout) {
		if (layout == null) {
			return;
		}
		final String json = layout.toJson();
		if (json.equals(lastSavedJson)) {
			return;
		}
		lastSavedJson = json;
		// 先写客户端本体：关闭界面后牌面立刻按新布局渲染，不必等网络回包
		final MinecraftClient client = MinecraftClient.getInstance();
		if (client != null && client.world != null) {
			final net.minecraft.block.entity.BlockEntity blockEntity = client.world.getBlockEntity(signPos);
			if (blockEntity instanceof BlockCRTRailwaySignWall1.BlockEntity wallSign) {
				wallSign.setSignLayoutLocal(json);
			} else if (blockEntity instanceof com.Nanbin.Registry.RegBlock.BlockCRTRailwaySign.BlockEntityCRTRailwaySign railwaySign) {
				railwaySign.setSignLayoutLocal(json);
			}
		}
		Registry.sendPacketToServer(new PacketUpdateCRTSignLayout(signPos, json));
	}

	@Override
	public boolean openBindingSelector(Screen parent, CRTSignElement.DataBinding binding,
			LongAVLTreeSet selectedIds, boolean clearBefore, @Nullable Runnable onChanged) {
		final MtrSignSelectors.DataType type = dataType(binding);
		if (type == MtrSignSelectors.DataType.NONE) {
			return false;
		}
		if (!MtrSignSelectors.hasData(type, signPos)) {
			return false;
		}
		return MtrSignSelectors.open(parent, type, signPos, selectedIds, clearBefore, onChanged);
	}

	/** 绑定类型 → MTR 选择器数据类型（1.20.1 的 listForBinding 的等价物）。 */
	private static MtrSignSelectors.DataType dataType(CRTSignElement.DataBinding binding) {
		return switch (binding) {
			case ROUTE_NAME, ROUTE_NUMBER, ROUTE_LINES -> MtrSignSelectors.DataType.ROUTE;
			case STATION -> MtrSignSelectors.DataType.STATION;
			case EXIT -> MtrSignSelectors.DataType.EXIT;
			case PLATFORM, NEXT_STATION, PREV_STATION -> MtrSignSelectors.DataType.PLATFORM;
			default -> MtrSignSelectors.DataType.NONE;
		};
	}

	@Override
	@Nullable
	public String describeId(CRTSignElement.DataBinding binding, long id) {
		return switch (binding) {
			case ROUTE_NAME -> resolver.getRouteName(id);
			case ROUTE_NUMBER -> {
				final String number = resolver.getRouteNumber(id);
				yield number != null ? number : resolver.getRouteName(id);
			}
			case ROUTE_LINES -> resolver.getRouteNumber(id);
			case STATION -> {
				final java.util.List<String> names = resolver.getStationNames(java.util.Collections.singletonList(id));
				yield names.isEmpty() ? null : names.get(0);
			}
			case EXIT -> resolver.getExitCode(id);
			case PLATFORM -> resolver.getPlatformName(id);
			case NEXT_STATION -> resolver.getNextStation(id);
			case PREV_STATION -> resolver.getPrevStation(id);
			default -> null;
		};
	}

	@Override
	public CRTSignDataResolver getResolver() {
		return resolver;
	}

	/** 判断坐标是否为墙挂牌（墙挂牌布局存在整条牌的起始方块上）。 */
	public static boolean isWallSign(BlockPos pos, @Nullable World world) {
		return world != null && world.getBlockState(pos).getBlock() instanceof BlockCRTRailwaySignWall1;
	}
}
