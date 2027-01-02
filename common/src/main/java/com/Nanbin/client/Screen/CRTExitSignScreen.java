package com.Nanbin.client.Screen;

import com.Nanbin.Registry.RegBlock.BlockCRTExitSign;
import com.Nanbin.Registry.RegBlock.BlockCRTExitSign.Arrow;
import com.Nanbin.mapping.MtrData;
import com.Nanbin.packet.ClientPacketHelper;
import com.Nanbin.uiHelper.NanbinUIIconPickerItem;
import com.Nanbin.uiHelper.NanbinUIScreen;
import it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import mtr.data.DataConverter;
import mtr.data.NameColorDataBase;
import mtr.data.Station;
import mtr.screen.DashboardListSelectorScreen;
import mtr.screen.EditStationScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;

/**
 * CRT 出口指示牌配置界面（NanbinUI 风格）。
 *
 * <ul>
 *   <li><b>箭头方向</b>：全部做成图标小方格单选——6 张基础箭头贴图，非对称箭头（左上 / 左 /
 *       左下 / 折返）另有一个镜像预览方格（flipped），点击即保存并刷新渲染；上下箭头图形
 *       左右对称，不提供翻转。翻转时整版式镜像（箭头换位换向、文字右对齐）。</li>
 *   <li><b>出口</b>：点击「选择出口」打开 MTR 原版的 {@link DashboardListSelectorScreen} 多选
 *       当前（就近）车站的出口；已选出口按顺序显示，点击条目即可移除。</li>
 *   <li><b>编辑车站出口</b>：打开 MTR 原版的 {@link EditStationScreen} 编辑车站出口名与目的地，
 *       关闭后回到本界面并刷新。</li>
 *   <li><b>自动保存</b>：每次修改都会经 C2S 包写入最下层方块实体并同步到客户端渲染端，
 *       关闭界面时做最后一次兜底提交。</li>
 * </ul>
 */
public class CRTExitSignScreen extends NanbinUIScreen {

	/** 自动保存节流间隔（毫秒）。 */
	private static final long AUTO_SAVE_INTERVAL_MS = 120L;

	private final BlockPos blockPos;
	private Arrow arrow = Arrow.LEFT;
	private boolean flip;
	private final List<String> exitNames = new ArrayList<>();

	private long lastAutoSaveMs;

	public CRTExitSignScreen(BlockPos blockPos) {
		super(Text.translatable("gui.nanbin.crt_exit_sign.title"));
		this.blockPos = blockPos;
		reloadFromWorld();
	}

	/** 从方块实体读取当前配置（最下层方块实体保存数据）。 */
	public void reloadFromWorld() {
		final BlockCRTExitSign.BlockEntity blockEntity = getBlockEntity();
		if (blockEntity == null) {
			return;
		}
		arrow = blockEntity.getArrow();
		flip = blockEntity.isFlipped();
		exitNames.clear();
		exitNames.addAll(blockEntity.getExitNames());
	}

	private BlockCRTExitSign.BlockEntity getBlockEntity() {
		final MinecraftClient minecraftClient = MinecraftClient.getInstance();
		if (minecraftClient == null || minecraftClient.world == null) {
			return null;
		}
		return minecraftClient.world.getBlockEntity(blockPos) instanceof BlockCRTExitSign.BlockEntity entity ? entity : null;
	}

	@Override
	protected void buildComponents() {
		addTitle(Text.translatable("gui.nanbin.crt_exit_sign.section.arrow"));
		addComponent(new NanbinUIIconPickerItem(List.of(
				arrowOption("arrow_up", Arrow.UP, false),
				arrowOption("arrow_up_left", Arrow.UP_LEFT, false),
				arrowOption("arrow_up_left", Arrow.UP_LEFT, true),
				arrowOption("arrow", Arrow.LEFT, false),
				arrowOption("arrow", Arrow.LEFT, true),
				arrowOption("arrow_down", Arrow.DOWN, false),
				arrowOption("arrow_down_left", Arrow.DOWN_LEFT, false),
				arrowOption("arrow_down_left", Arrow.DOWN_LEFT, true),
				arrowOption("arrow_turn_back", Arrow.TURN_BACK, false),
				arrowOption("arrow_turn_back", Arrow.TURN_BACK, true)), ARROW_TEXTURE_SIZE, 5));

		final Station station = ClientPacketHelper.findStationForSelectionCached(blockPos);
		addTitle(Text.translatable("gui.nanbin.crt_exit_sign.section.exits"));
		addConfig(Text.translatable("gui.nanbin.crt_exit_sign.choose_exits"), this::chooseExits)
				.setIcon(new Identifier("nanbin:textures/block/sign/crt_exit_up.png")).setEnabled(station != null);

		if (exitNames.isEmpty()) {
			addConfig(Text.translatable("gui.nanbin.crt_exit_sign.no_exits"))
					.setIcon(new Identifier("nanbin:textures/block/sign/cross.png")).setEnabled(false);
		} else {
			addTitle(Text.translatable("gui.nanbin.crt_exit_sign.selected_exits"));
			for (final String exitName : new ArrayList<>(exitNames)) {
				addConfig(exitLabel(station, exitName), () -> {
					exitNames.remove(exitName);
					autoSave(true);
					rebuild();
				}).setIcon(new Identifier("mtr:textures/block/sign/exit_letter.png"));
			}
			addConfig(Text.translatable("gui.nanbin.crt_exit_sign.clear_exits"), () -> {
				exitNames.clear();
				autoSave(true);
				rebuild();
			});
		}

		addTitle(Text.translatable("gui.nanbin.crt_exit_sign.section.actions"));
		addConfig(Text.translatable("gui.nanbin.crt_exit_sign.edit_station_exits"), this::editStationExits).setEnabled(station != null).setIcon(new Identifier("mtr:textures/item/dashboard.png"));
		addConfig(Text.translatable("gui.done"), this::close);
	}

	/** 已选出口条目显示：出口名 + 首个目的地（若有）。 */
	private static Text exitLabel(Station station, String exitName) {
		final MtrData.StationExit exit = MtrData.findStationExit(station, exitName);
		if (exit != null && exit.destinations() != null && !exit.destinations().isEmpty()) {
			final String first = exit.destinations().get(0);
			if (first != null && !first.isEmpty()) {
				return Text.literal(exitName + "  " + first);
			}
		}
		return Text.literal(exitName);
	}

	private static final int ARROW_TEXTURE_SIZE = 300;

	/** 图标小方格选项：textureName 是基础箭头贴图，flip=true 的方格渲染时水平镜像预览。 */
	private NanbinUIIconPickerItem.Option arrowOption(String textureName, Arrow target, boolean flipped) {
		return new NanbinUIIconPickerItem.Option(
				new Identifier("nanbin", "textures/block/sign/" + textureName + ".png"),
				flipped,
				() -> arrow == target && flip == flipped,
				() -> selectArrow(target, flipped));
	}

	private void selectArrow(Arrow newArrow, boolean newFlip) {
		if (arrow == newArrow && flip == newFlip) {
			return;
		}
		arrow = newArrow;
		flip = newFlip;
		autoSave(true);
	}

	/** 打开 MTR 原版多选列表选择当前车站的出口；选完立即自动保存并刷新列表。 */
	private void chooseExits() {
		final Station station = ClientPacketHelper.findStationForSelection(blockPos);
		final List<MtrData.StationExit> exits = MtrData.stationExits(station);
		final List<NameColorDataBase> list = new ArrayList<>();
		final List<String> knownNames = new ArrayList<>();
		final LongAVLTreeSet selectedIds = new LongAVLTreeSet();
		for (final MtrData.StationExit exit : exits) {
			if (exit.name() == null || exit.name().isEmpty()) {
				continue;
			}
			final long id = MtrData.serializeExit(exit.name());
			if (id == 0L) {
				continue;
			}
			final String preview = exit.destinations() == null || exit.destinations().isEmpty()
					|| exit.destinations().get(0) == null ? "" : exit.destinations().get(0);
			list.add(new DataConverter(id, exit.name() + (preview.isEmpty() ? "" : " " + preview), 0));
			knownNames.add(exit.name());
			if (exitNames.contains(exit.name())) {
				selectedIds.add(id);
			}
		}
		if (list.isEmpty()) {
			return;
		}
		final Screen thisScreen = this;
		MinecraftClient.getInstance().setScreen(new DashboardListSelectorScreen(() -> {
			MinecraftClient.getInstance().setScreen(thisScreen);
			// 按车站出口列表顺序写回；选择屏只返回 id 集合
			final List<String> updated = new ArrayList<>();
			for (int i = 0; i < knownNames.size(); i++) {
				if (selectedIds.contains((long) MtrData.serializeExit(knownNames.get(i)))) {
					updated.add(knownNames.get(i));
				}
			}
			exitNames.clear();
			exitNames.addAll(updated);
			autoSave(true);
			rebuild();
		}, list, selectedIds, false, false));
	}

	/** 打开 MTR 原版车站编辑屏（编辑出口名与目的地）；关闭后回到本界面并刷新。 */
	private void editStationExits() {
		final Station station = ClientPacketHelper.findStationForSelection(blockPos);
		if (station == null) {
			return;
		}
		MinecraftClient.getInstance().setScreen(new StationExitEditScreen(station, this));
	}

	/** 自动保存：把当前配置经 C2S 包写入最下层方块实体并同步到渲染端。 */
	private void autoSave(boolean force) {
		final long now = System.currentTimeMillis();
		if (!force && now - lastAutoSaveMs < AUTO_SAVE_INTERVAL_MS) {
			return;
		}
		lastAutoSaveMs = now;
		ClientPacketHelper.saveCRTExitSign(blockPos, arrow, flip, exitNames);
	}

	@Override
	public void close() {
		autoSave(true);
		super.close();
	}

	/**
	 * 包装 MTR 原版 {@link EditStationScreen}：关闭时其父级 dashboard 为 null 会直接回到游戏，
	 * 这里改为回到配置界面并刷新（出口列表可能已变化）。
	 */
	private static final class StationExitEditScreen extends EditStationScreen {
		private final CRTExitSignScreen returnScreen;

		private StationExitEditScreen(Station station, CRTExitSignScreen returnScreen) {
			super(station, null);
			this.returnScreen = returnScreen;
		}

		@Override
		public void close() {
			super.close();
			final MinecraftClient minecraftClient = MinecraftClient.getInstance();
			if (minecraftClient != null) {
				minecraftClient.setScreen(returnScreen);
				returnScreen.reloadFromWorld();
				returnScreen.rebuild();
			}
		}
	}
}
