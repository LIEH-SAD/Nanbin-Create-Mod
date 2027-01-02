package com.Nanbin.uiHelper;

import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;

import javax.annotation.Nullable;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * 水平滑块配置项：与 {@link NanbinUITextFieldItem} 搭配使用，方便玩家拖动调节数值。
 *
 * <p>样式沿用 NanbinUI（常态 20% 不透明度 #000000，悬停淡入到 40% #FFFFFF）；
 * 轨道按最小值到最大值线性映射，支持点击跳转与按住拖动。
 * 对称区间（min &lt; 0 &lt; max）从中心零点向两侧填充，直观显示正负偏移。</p>
 */
public class NanbinUISliderItem extends NanbinUIComponent {

	public static final int HEIGHT = 20;
	private static final int INSET = 6;
	private static final int LABEL_GAP = 8;
	private static final int TRACK_HEIGHT = 4;
	private static final int THUMB_WIDTH = 6;
	private static final int THUMB_HEIGHT = 12;
	private static final int TRACK_COLOR = 0x40000000;
	private static final int FILL_COLOR = 0xB055AAFF;
	private static final int THUMB_COLOR = 0xE0FFFFFF;
	private static final int TEXT_COLOR = 0xFFFFFFFF;

	@Nullable
	private final Text label;
	private final float min;
	private final float max;
	private final float step;
	private float value;
	@Nullable
	private Consumer<Float> changedListener;

	private int trackX;
	private int trackWidth;
	private int valueWidth;
	private float hoverAmount;
	private boolean dragging;

	public NanbinUISliderItem(@Nullable Text label, float min, float max, float step, float initialValue) {
		this.label = label;
		this.min = min;
		this.max = max;
		this.step = step > 0 ? step : (max - min) / 60F;
		this.value = clamp(initialValue, min, max);
		this.topMargin = 1;
	}

	public NanbinUISliderItem setChangedListener(@Nullable Consumer<Float> listener) {
		this.changedListener = listener;
		return this;
	}

	public float getValue() {
		return value;
	}

	/** 更新滑块位置；{@code notify} 为 false 时不触发回调（用于同步文本框进来的值）。 */
	public void setValue(float newValue, boolean notify) {
		final float clamped = clamp(newValue, min, max);
		if (Math.abs(clamped - value) < 1e-5F) {
			return;
		}
		value = clamped;
		if (notify && changedListener != null) {
			changedListener.accept(value);
		}
	}

	@Override
	public int getHeight() {
		return HEIGHT;
	}

	@Override
	public boolean isDragging() {
		return dragging;
	}

	@Override
	protected void onLayout() {
		final TextRenderer tr = net.minecraft.client.MinecraftClient.getInstance().textRenderer;
		// 按区间端点的最大显示宽度预留位置，拖动时轨道长度不会抖动
		valueWidth = Math.max(tr.getWidth(format(min)), tr.getWidth(format(max))) + 2;
		final int labelWidth = label == null ? 0 : tr.getWidth(label) + LABEL_GAP;
		trackX = x + INSET + labelWidth;
		trackWidth = Math.max(8, x + width - INSET - valueWidth - LABEL_GAP - trackX);
	}

	@Override
	public void render(DrawContext context, TextRenderer textRenderer, int mouseX, int mouseY, float delta) {
		final boolean active = isMouseOver(mouseX, mouseY) || dragging;
		hoverAmount = approach(hoverAmount, active ? 1.0F : 0.0F, delta / FADE_TICKS);

		context.fill(x, y, x + width, y + HEIGHT, hoverColor(hoverAmount));
		if (label != null) {
			context.drawTextWithShadow(textRenderer, trim(textRenderer, label.getString(), trackX - x - INSET - LABEL_GAP),
					x + INSET, y + (HEIGHT - 8) / 2, TEXT_COLOR);
		}

		final int trackY = y + (HEIGHT - TRACK_HEIGHT) / 2;
		context.fill(trackX, trackY, trackX + trackWidth, trackY + TRACK_HEIGHT, TRACK_COLOR);
		final int thumbX = getThumbX();
		final int originX = min < 0F && max > 0F ? getXForValue(0F) : trackX;
		context.fill(Math.min(originX, thumbX), trackY, Math.max(originX, thumbX) + THUMB_WIDTH / 2,
				trackY + TRACK_HEIGHT, FILL_COLOR);
		context.fill(thumbX, y + (HEIGHT - THUMB_HEIGHT) / 2, thumbX + THUMB_WIDTH,
				y + (HEIGHT + THUMB_HEIGHT) / 2, THUMB_COLOR);

		final String shown = format(value);
		context.drawTextWithShadow(textRenderer, shown, x + width - INSET - textRenderer.getWidth(shown),
				y + (HEIGHT - 8) / 2, TEXT_COLOR);
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (button != 0 || mouseX < x || mouseX >= x + width || mouseY < y || mouseY >= getBottom()) {
			return false;
		}
		dragging = true;
		setFromMouse(mouseX);
		return true;
	}

	@Override
	public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
		if (!dragging) {
			return false;
		}
		setFromMouse(mouseX);
		return true;
	}

	@Override
	public void mouseReleased() {
		dragging = false;
	}

	private void setFromMouse(double mouseX) {
		final double ratio = Math.max(0.0, Math.min(1.0, (mouseX - trackX) / (double) trackWidth));
		final float raw = min + (float) ratio * (max - min);
		final float snapped = Math.round(raw / step) * step;
		setValue(snapped, true);
	}

	private int getThumbX() {
		return Math.max(trackX, Math.min(trackX + trackWidth - THUMB_WIDTH, getXForValue(value)));
	}

	private int getXForValue(float v) {
		return trackX + (int) Math.round((v - min) / (max - min) * trackWidth) - THUMB_WIDTH / 2;
	}

	private static float clamp(float v, float min, float max) {
		return Math.max(min, Math.min(max, v));
	}

	private static String format(float value) {
		if (Math.abs(value) < 0.005F) {
			return "0";
		}
		return String.format(Locale.ROOT, "%.2f", value).replaceAll("0+$", "").replace("\\.$", "");
	}
}
