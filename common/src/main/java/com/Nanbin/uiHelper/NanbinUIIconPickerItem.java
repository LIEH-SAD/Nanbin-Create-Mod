package com.Nanbin.uiHelper;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 图标小方格单选组件：横向排列一组正方形图标按钮，选中的方格高亮描边。
 *
 * <p>用于出口指示牌的箭头方向选择：每个方格黄底 + 箭头贴图，点击即选中；
 * 选中状态由 {@link Option#selected()} 实时读取，组件本身不保存状态。</p>
 */
public class NanbinUIIconPickerItem extends NanbinUIComponent {

	/** 单个方格边长与间距（像素）。 */
	private static final int TILE_SIZE = 22;
	private static final int TILE_GAP = 4;
	private static final int PADDING_X = 4;
	private static final int PADDING_Y = 2;
	private static final int ICON_INSET = 3;
	private static final int HEIGHT = TILE_SIZE + PADDING_Y * 2;

	private static final int COLOR_TILE_SELECTED = 0xFFFFF200;
	private static final int COLOR_TILE_NORMAL = 0x66FFF200;
	private static final int COLOR_TILE_HOVER = 0xCCFFF200;
	private static final int COLOR_BORDER_SELECTED = 0xFFFFFFFF;
	private static final int COLOR_BORDER_HOVER = 0x99FFFFFF;

	private final List<Option> options;
	private final int textureSize;
	private final float[] hoverAmounts;

	public NanbinUIIconPickerItem(List<Option> options, int textureSize) {
		this.options = new ArrayList<>(options);
		this.textureSize = textureSize;
		this.hoverAmounts = new float[options.size()];
		this.topMargin = 4;
	}

	@Override
	public int getHeight() {
		return HEIGHT;
	}

	@Override
	public void render(DrawContext context, TextRenderer textRenderer, int mouseX, int mouseY, float delta) {
		for (int i = 0; i < options.size(); i++) {
			final Option option = options.get(i);
			final int tileX = x + PADDING_X + i * (TILE_SIZE + TILE_GAP);
			final int tileY = y + PADDING_Y;
			final boolean hovered = mouseX >= tileX && mouseX < tileX + TILE_SIZE && mouseY >= tileY && mouseY < tileY + TILE_SIZE;
			final boolean selected = option.selected().getAsBoolean();
			hoverAmounts[i] = approach(hoverAmounts[i], hovered ? 1F : 0F, delta / FADE_TICKS);

			final int background = selected ? COLOR_TILE_SELECTED : lerpColor(COLOR_TILE_NORMAL, COLOR_TILE_HOVER, hoverAmounts[i]);
			context.fill(tileX, tileY, tileX + TILE_SIZE, tileY + TILE_SIZE, background);

			if (selected) {
				drawBorder(context, tileX, tileY, TILE_SIZE, COLOR_BORDER_SELECTED);
			} else if (hoverAmounts[i] > 0.02F) {
				drawBorder(context, tileX, tileY, TILE_SIZE, lerpColor(0x00FFFFFF, COLOR_BORDER_HOVER, hoverAmounts[i]));
			}

			final int iconSize = TILE_SIZE - ICON_INSET * 2;
			final float iconAlpha = selected ? 1F : 0.72F + 0.28F * hoverAmounts[i];
			RenderSystem.setShaderColor(1F, 1F, 1F, iconAlpha);
			context.drawTexture(option.icon(), tileX + ICON_INSET, tileY + ICON_INSET, iconSize, iconSize,
					0, 0, textureSize, textureSize, textureSize, textureSize);
			RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
		}
	}

	private static void drawBorder(DrawContext context, int x, int y, int size, int color) {
		context.fill(x, y, x + size, y + 1, color);
		context.fill(x, y + size - 1, x + size, y + size, color);
		context.fill(x, y + 1, x + 1, y + size - 1, color);
		context.fill(x + size - 1, y + 1, x + size, y + size - 1, color);
	}

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (button != 0) {
			return false;
		}
		for (int i = 0; i < options.size(); i++) {
			final int tileX = x + PADDING_X + i * (TILE_SIZE + TILE_GAP);
			final int tileY = y + PADDING_Y;
			if (mouseX >= tileX && mouseX < tileX + TILE_SIZE && mouseY >= tileY && mouseY < tileY + TILE_SIZE) {
				final Runnable onSelect = options.get(i).onSelect();
				if (onSelect != null) {
					onSelect.run();
				}
				return true;
			}
		}
		return false;
	}

	private static int lerpColor(int from, int to, float t) {
		final float amount = Math.max(0F, Math.min(1F, t));
		final int a = Math.round((from >>> 24) + ((to >>> 24) - (from >>> 24)) * amount);
		final int r = Math.round(((from >> 16) & 0xFF) + (((to >> 16) & 0xFF) - ((from >> 16) & 0xFF)) * amount);
		final int g = Math.round(((from >> 8) & 0xFF) + (((to >> 8) & 0xFF) - ((from >> 8) & 0xFF)) * amount);
		final int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * amount);
		return (a << 24) | (r << 16) | (g << 8) | b;
	}

	/** 单个选项：图标贴图 + 选中状态 + 点击回调。 */
	public record Option(Identifier icon, BooleanSupplier selected, Runnable onSelect) {
	}
}
