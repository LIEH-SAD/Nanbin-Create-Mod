package com.Nanbin.client.Screen;

import com.Nanbin.Registry.RegBlock.BlockCRTTransferSign.BlockEntity;
import com.Nanbin.Registry.RegBlock.BlockCRTTransferSign.BlockEntity.TransferLine;
import com.Nanbin.client.Drawing.CustomFontTextureCache;
import com.Nanbin.packet.ClientPacketHelper;
import com.Nanbin.uiHelper.NanbinUIScreen;
import com.Nanbin.uiHelper.NanbinUISliderItem;
import it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import mtr.client.ClientData;
import mtr.data.NameColorDataBase;
import mtr.screen.DashboardListSelectorScreen;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * 换乘指示牌配置界面（NanbinUI 风格：大标题 + 小标题 + 文本框/滑块 + 右侧滚动条）。
 *
 * <ul>
 *   <li><b>换乘线路</b>：点击「选择换乘线路」打开 MTR 原版的 {@link DashboardListSelectorScreen}
 *       多选线路；已选线路按列表顺序显示为一排配置项，左侧色块为线路色。</li>
 *   <li><b>变换</b>：旋转角度（俯视顺时针为正，单位度）与 X/Y/Z 位移（单位格 = 米）每个文本框
 *       下方配套一根水平滑块，拖动即可实时调节；位移限制在 ±3 m 以内。</li>
 *   <li><b>自动保存</b>：任何修改（线路、文本框、滑块、重置）都会立即经 C2S 包写入方块实体并同步到渲染端，
 *       无需保存按钮，关闭界面时做最后一次兜底提交。</li>
 * </ul>
 */
public class CRTTransferSignScreen extends NanbinUIScreen {

	private static final int MAX_INPUT_LENGTH = 8;
	/** 旋转角度允许范围（度）。 */
	private static final float ROTATION_LIMIT = 360F;
	/** 位移允许范围（米/格）：限制在 ±3 m 以内。 */
	private static final float OFFSET_LIMIT = 3F;
	/** 自动保存节流间隔（毫秒），避免拖动滑块时每帧发包。 */
	private static final long AUTO_SAVE_INTERVAL_MS = 120L;

	private final BlockPos blockPos;
	private final LongAVLTreeSet selectedRouteIds = new LongAVLTreeSet();

	private String rotationText;
	private String offsetXText;
	private String offsetYText;
	private String offsetZText;

	private long lastAutoSaveMs;

	public CRTTransferSignScreen(BlockPos blockPos) {
		super(Text.translatable("gui.nanbin.crt_transfer_sign.title"));
		this.blockPos = blockPos;

		float rotation = 0F;
		float offsetX = 0F;
		float offsetY = 0F;
		float offsetZ = 0F;
		final BlockEntity blockEntity = getBlockEntity();
		if (blockEntity != null) {
			for (final long routeId : blockEntity.getRouteIds()) {
				selectedRouteIds.add(routeId);
			}
			rotation = blockEntity.getRotation();
			offsetX = blockEntity.getOffsetX();
			offsetY = blockEntity.getOffsetY();
			offsetZ = blockEntity.getOffsetZ();
		}
		rotationText = format(rotation);
		offsetXText = format(offsetX);
		offsetYText = format(offsetY);
		offsetZText = format(offsetZ);
	}

	private BlockEntity getBlockEntity() {
		final MinecraftClient minecraftClient = MinecraftClient.getInstance();
		if (minecraftClient == null || minecraftClient.world == null) {
			return null;
		}
		return minecraftClient.world.getBlockEntity(blockPos) instanceof BlockEntity entity ? entity : null;
	}

	@Override
	protected void buildComponents() {
		// ---- 换乘线路 ----
		addTitle(Text.translatable("gui.nanbin.crt_transfer_sign.section.routes"));
		addConfig(Text.translatable("gui.nanbin.crt_transfer_sign.choose_routes"), this::chooseRoutes).setIcon(new Identifier("mtr:textures/block/sign/line.png"));
		if (selectedRouteIds.isEmpty()) {
			addConfig(Text.translatable("gui.nanbin.crt_transfer_sign.no_routes")).setEnabled(false).setIcon(new Identifier("mtr:textures/block/sign/logo_grayscale.png"));
		} else {
			for (final long routeId : selectedRouteIds) {
				final TransferLine line = BlockEntity.resolveLine(routeId);
				if (line == null) {
					addConfig(Text.translatable("gui.nanbin.crt_transfer_sign.unknown_route", routeId)).setEnabled(false).setIcon(new Identifier("nanbin:textures/block/sign/cross.png"));
				} else {
					addConfig(Text.literal(line.label()))
							.setIcon(CustomFontTextureCache.instance.getSolidColorTexture(line.color() | 0xFF000000))
							.setEnabled(false);
				}
			}
		}

		// ---- 变换：每个文本框下面配套一根滑块，实时联动并自动保存 ----
		addTitle(Text.translatable("gui.nanbin.crt_transfer_sign.section.transform"));
		addTransformField("gui.nanbin.crt_transfer_sign.rotation", rotationText,
				-ROTATION_LIMIT, ROTATION_LIMIT, 1F,
				text -> rotationText = text,
				value -> rotationText = format(value));
		addTransformField("gui.nanbin.crt_transfer_sign.offset_x", offsetXText,
				-OFFSET_LIMIT, OFFSET_LIMIT, 0.05F,
				text -> offsetXText = text,
				value -> offsetXText = format(value));
		addTransformField("gui.nanbin.crt_transfer_sign.offset_y", offsetYText,
				-OFFSET_LIMIT, OFFSET_LIMIT, 0.05F,
				text -> offsetYText = text,
				value -> offsetYText = format(value));
		addTransformField("gui.nanbin.crt_transfer_sign.offset_z", offsetZText,
				-OFFSET_LIMIT, OFFSET_LIMIT, 0.05F,
				text -> offsetZText = text,
				value -> offsetZText = format(value));
		addConfig(Text.translatable("gui.nanbin.crt_transfer_sign.reset"), this::resetTransform);

		// ---- 操作：全部改动自动保存 ----
		addTitle(Text.translatable("gui.nanbin.crt_transfer_sign.section.actions"));
		addConfig(Text.translatable("gui.done"), this::close);
	}

	/** 创建「文本框 + 配套滑块」一组，双向同步并触发自动保存。 */
	private void addTransformField(String translationKey, String initialText,
			float min, float max, float sliderStep,
			java.util.function.Consumer<String> textSink,
			java.util.function.Consumer<Float> sliderSink) {
		final com.Nanbin.uiHelper.NanbinUITextFieldItem field = addTextField(Text.translatable(translationKey), initialText, MAX_INPUT_LENGTH);
		field.setChangedListener(text -> {
			textSink.accept(text);
			autoSave(false);
		});
		final NanbinUISliderItem slider = addSlider(null, min, max, sliderStep, parse(initialText, min, max));
		slider.setChangedListener(value -> {
			sliderSink.accept(value);
			final String formatted = format(value);
			field.setText(formatted);
			autoSave(false);
		});
	}

	/** 打开 MTR 原版的多选列表选择换乘线路；选完立即自动保存并回到本界面刷新列表。 */
	private void chooseRoutes() {
		final List<NameColorDataBase> routes = new ArrayList<>(ClientData.ROUTES);
		routes.sort(Comparator.comparing(data -> data.name == null ? "" : data.name));
		final Screen thisScreen = this;
		MinecraftClient.getInstance().setScreen(new DashboardListSelectorScreen(() -> {
			MinecraftClient.getInstance().setScreen(thisScreen);
			autoSave(true);
			rebuild();
		}, routes, selectedRouteIds, false, false));
	}

	private void resetTransform() {
		rotationText = "0";
		offsetXText = "0";
		offsetYText = "0";
		offsetZText = "0";
		autoSave(true);
		// 文本框与滑块内容来自字段，重建后即回到默认值
		rebuild();
	}

	/** 自动保存：把当前配置经 C2S 包写入方块实体并同步到渲染端。 */
	private void autoSave(boolean force) {
		final long now = System.currentTimeMillis();
		if (!force && now - lastAutoSaveMs < AUTO_SAVE_INTERVAL_MS) {
			return;
		}
		lastAutoSaveMs = now;
		ClientPacketHelper.saveCRTTransferSign(blockPos, selectedRouteIds.toLongArray(),
				parse(rotationText, -ROTATION_LIMIT, ROTATION_LIMIT),
				parse(offsetXText, -OFFSET_LIMIT, OFFSET_LIMIT),
				parse(offsetYText, -OFFSET_LIMIT, OFFSET_LIMIT),
				parse(offsetZText, -OFFSET_LIMIT, OFFSET_LIMIT));
	}

	@Override
	public void close() {
		autoSave(true);
		super.close();
	}

	/** 解析文本框内容：非法输入按 0 处理，结果夹到 [min, max]。 */
	private static float parse(String text, float min, float max) {
		if (text == null) {
			return 0F;
		}
		try {
			final float value = Float.parseFloat(text.trim());
			if (Float.isNaN(value) || Float.isInfinite(value)) {
				return 0F;
			}
			return Math.max(min, Math.min(max, value));
		} catch (NumberFormatException e) {
			return 0F;
		}
	}

	/** 把方块实体里的浮点数写回文本框：整数不带小数点，其余最多两位小数。 */
	private static String format(float value) {
		if (value == Math.round(value)) {
			return Long.toString(Math.round(value));
		}
		return String.format(Locale.ROOT, "%.2f", value);
	}
}
