package com.Nanbin.uiHelper;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.util.Identifier;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * 图标小方格单选组件：横向排列一组正方形图标按钮，选中的方格高亮描边。
 *
 * <p>用于出口指示牌的箭头方向选择：每个方格黄底 + 箭头贴图，点击即选中；
 * 选中状态由 {@link Option#selected()} 实时读取，组件本身不保存状态。
 * 方格按 {@code columns} 个一行排列，超出自动换行。</p>
 */
public class NanbinUIIconPickerItem extends NanbinUIComponent {

	/** 单个方格边长与间距（像素）。 */
	private static final int TILE_SIZE = 22;
	private static final int TILE_GAP = 4;
	private static final int PADDING_X = 4;
	private static final int PADDING_Y = 2;
	private static final int ICON_INSET = 3;

	private static final int COLOR_TILE_SELECTED = 0xFFFFF200;
	private static final int COLOR_TILE_NORMAL = 0x66FFF200;
	private static final int COLOR_TILE_HOVER = 0xCCFFF200;
	private static final int COLOR_BORDER_SELECTED = 0xFFFFFFFF;
	private static final int COLOR_BORDER_HOVER = 0x99FFFFFF;

	/**
	 * 水平镜像矩阵：绕 Y 轴旋转 180°（x、z 同时取反）。
	 * 不用 {@code scale(-1, 1)}——负行列式会把四边形翻成背面，被 MC 的背面剔除剔除成空白。
	 */
	private static final Matrix4f MIRROR_X = new Matrix4f().rotationY((float) Math.PI);

	private final List<Option> options;
	private final int textureSize;
	/** 每行方格数；超出时自动换行（高度按行数增加）。 */
	private final int columns;
	private final int rows;
	private final float[] hoverAmounts;

	public NanbinUIIconPickerItem(List<Option> options, int textureSize) {
		this(options, textureSize, options.size());
	}

	/**
	 * @param columns 每行方格数；多于该数量的方格自动换到下一行（从左往右排）。
	 *                注意 {@link #getHeight()} 在排版时先于宽度确定，因此列数必须显式给出。
	 */
	public NanbinUIIconPickerItem(List<Option> options, int textureSize, int columns) {
		this.options = new ArrayList<>(options);
		this.textureSize = textureSize;
		this.columns = Math.max(1, columns);
		this.rows = (options.size() + this.columns - 1) / this.columns;
		this.hoverAmounts = new float[options.size()];
		this.topMargin = 4;
	}

	@Override
	public int getHeight() {
		return PADDING_Y * 2 + rows * TILE_SIZE + (rows - 1) * TILE_GAP;
	}

	/** 第 i 个方格相对组件左上角的偏移。 */
	private int tileOffsetX(int index) {
		return PADDING_X + (index % columns) * (TILE_SIZE + TILE_GAP);
	}

	private int tileOffsetY(int index) {
		return PADDING_Y + (index / columns) * (TILE_SIZE + TILE_GAP);
	}

	@Override
	public void render(DrawContext context, TextRenderer textRenderer, int mouseX, int mouseY, float delta) {
		for (int i = 0; i < options.size(); i++) {
			final Option option = options.get(i);
			final int tileX = x + tileOffsetX(i);
			final int tileY = y + tileOffsetY(i);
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
			if (option.flip()) {
				// 镜像预览：以图标中心为轴水平翻转绘制，不需要单独的翻转贴图资源
				context.getMatrices().push();
				final float cx = tileX + ICON_INSET + iconSize / 2F;
				final float cy = tileY + ICON_INSET + iconSize / 2F;
				context.getMatrices().translate(cx, cy, 0);
				context.getMatrices().multiplyPositionMatrix(MIRROR_X);
				context.getMatrices().translate(-cx, -cy, 0);
			}
			context.drawTexture(option.icon(), tileX + ICON_INSET, tileY + ICON_INSET, iconSize, iconSize,
					0, 0, textureSize, textureSize, textureSize, textureSize);
			if (option.flip()) {
				context.getMatrices().pop();
			}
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
			final int tileX = x + tileOffsetX(i);
			final int tileY = y + tileOffsetY(i);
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

	/** 单个选项：图标贴图 + 是否镜像预览（flipped）+ 选中状态 + 点击回调。 */
	public record Option(Identifier icon, boolean flip, BooleanSupplier selected, Runnable onSelect) {

		/** 不镜像的便捷构造。 */
		public Option(Identifier icon, BooleanSupplier selected, Runnable onSelect) {
			this(icon, false, selected, onSelect);
		}
	}
}
