package com.Nanbin.client.CRTRailwaySignEditor.editor;

import com.Nanbin.mapping.GuiDrawing;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.util.Identifier;

import org.jetbrains.annotations.Nullable;

/**
 * CRT 导视牌编辑器的 GUI 图标图集（用图片图标替代文字/汉字字形，避免不同语言字体缺字）。
 *
 * <p>图集由 {@code tools/gen_editor_icons.py} 生成：
 * {@code assets/nanbin/textures/gui/editor_icons.png}，512×512、32×32 格、每格 16×16。
 * 单元格索引 {@code cellIndex = iconIndex * VARIANTS + variantIndex}，
 * 行优先（{@code col = cellIndex % 32, row = cellIndex / 32}）。</p>
 *
 * <p>{@code variantIndex} 由「浅色/深色 × 普通/强调/禁用/危险」组合决定，
 * 颜色与 {@link CRTEditorTheme} 的 token 对齐，因此深色模式会自动换成深色一套图标，
 * 不需要运行时着色（避免 {@code RenderSystem.setShaderColor} 污染同一批次里的其它矩形）。</p>
 */
public final class CRTEditorIcons {

	/** 图标图集（每个 cell 16×16）。 */
	public static final Identifier TEXTURE = new Identifier("nanbin", "textures/gui/editor_icons.png");

	/** 图集每行/每列的格数。 */
	private static final int GRID = 32;
	/** 每个图标的变体数（浅/深 × 普通/强调/禁用/危险）。 */
	private static final int VARIANTS = 8;
	/** 一个图标的逻辑尺寸（GUI 像素）。 */
	public static final int SIZE = 16;

	/** 图标状态（决定用哪一套颜色变体）。 */
	public enum State {
		/** 普通。 */
		NORMAL,
		/** hover / 选中（强调色）。 */
		ACTIVE,
		/** 禁用（浅灰）。 */
		DISABLED,
		/** 危险操作（红色）。 */
		DANGER
	}

	/** 图集里的图标；顺序必须与 {@code tools/gen_editor_icons.py} 的清单一致。 */
	public enum Icon {
		UNDO,
		REDO,
		CLOSE,
		CHEVRON_LEFT,
		CHEVRON_RIGHT,
		CHEVRON_DOWN,
		ZOOM_IN,
		ZOOM_OUT,
		COPY,
		CUT,
		PASTE,
		DELETE,
		MOVE_LEFT,
		MOVE_RIGHT,
		ROW_UP,
		ROW_DOWN,
		ROW_COLOR,
		DRAG_HANDLE,
		SELECT_ALL,
		ADD_ROW,
		BOARD_COPY,
		BOARD_PASTE,
		BOARD_CLEAR,
		NONE,
		ARROW_UP,
		ARROW_DOWN,
		ARROW_LEFT,
		ARROW_RIGHT,
		ARROW_LEFT_UP,
		ARROW_RIGHT_UP,
		ARROW_LEFT_DOWN,
		ARROW_RIGHT_DOWN
	}

	private CRTEditorIcons() {
	}

	/**
	 * 在 (x, y) 绘制 16×16 图标（左上角对齐）。
	 *
	 * @return false 表示没有绘制上下文（事件阶段）或绘制失败
	 */
	public static boolean draw(@Nullable CRTEditorWidgets.Ctx c, @Nullable Icon icon, int x, int y, State state) {
		if (c == null || c.graphics == null || icon == null) {
			return false;
		}
		final int cell = icon.ordinal() * VARIANTS + variant(state == null ? State.NORMAL : state);
		final int col = cell % GRID;
		final int row = cell / GRID;
		final float u1 = col / (float) GRID;
		final float v1 = row / (float) GRID;
		final float u2 = (col + 1) / (float) GRID;
		final float v2 = (row + 1) / (float) GRID;
		try {
			// 图集是预先着色的，画之前把 shader 颜色重置为白，避免被上一处绘制染色
			RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
			final GuiDrawing drawing = new GuiDrawing(c.graphics);
			drawing.beginDrawingTexture(TEXTURE);
			drawing.drawTexture(x, y, x + SIZE, y + SIZE, u1, v1, u2, v2);
			drawing.finishDrawingTexture();
			return true;
		} catch (Throwable ignored) {
			// 图集缺失 / 资源未加载时静默跳过，界面仍然可用
			return false;
		}
	}

	/** 在矩形 (x, y, w, h) 内居中绘制一个图标。 */
	public static boolean drawIn(@Nullable CRTEditorWidgets.Ctx c, @Nullable Icon icon, int x, int y, int w, int h, State state) {
		if (c == null || icon == null) {
			return false;
		}
		return draw(c, icon, x + (w - SIZE) / 2, y + (h - SIZE) / 2, state);
	}

	/** 在 (centerX, centerY) 居中绘制一个图标。 */
	public static boolean drawCentered(@Nullable CRTEditorWidgets.Ctx c, @Nullable Icon icon, int centerX, int centerY, State state) {
		return draw(c, icon, centerX - SIZE / 2, centerY - SIZE / 2, state);
	}

	/** 由「是否可用 / 是否高亮 / 是否危险」推导图标状态。 */
	public static State state(boolean enabled, boolean highlighted, boolean danger) {
		if (!enabled) {
			return State.DISABLED;
		}
		if (danger && highlighted) {
			return State.DANGER;
		}
		return highlighted ? State.ACTIVE : State.NORMAL;
	}

	/** 变体序号：浅色 0~3、深色 4~7。 */
	private static int variant(State state) {
		final int base = CRTEditorTheme.isDarkMode() ? 4 : 0;
		switch (state) {
			case ACTIVE:
				return base + 1;
			case DISABLED:
				return base + 2;
			case DANGER:
				return base + 3;
			case NORMAL:
			default:
				return base;
		}
	}
}
