package com.Nanbin.client.CRTRailwaySignEditor.editor;

import com.mojang.blaze3d.systems.RenderSystem;
import org.mtr.mapping.holder.Identifier;
import org.mtr.mapping.mapper.GuiDrawing;

import javax.annotation.Nullable;

/** GUI icon atlas for the sign editor. Atlas cells are pre-tinted by theme and interaction state. */
public final class CRTEditorIcons {

	public static final Identifier TEXTURE = new Identifier("nanbin", "textures/gui/editor_icons.png");
	private static final int GRID = 32;
	private static final int VARIANTS = 8;
	public static final int SIZE = 16;

	public enum State { NORMAL, ACTIVE, DISABLED, DANGER }

	/** Order matches tools/gen_editor_icons.py and the committed editor_icons.png atlas. */
	public enum Icon {
		UNDO, REDO, CLOSE, CHEVRON_LEFT, CHEVRON_RIGHT, CHEVRON_DOWN, ZOOM_IN, ZOOM_OUT,
		COPY, CUT, PASTE, DELETE, MOVE_LEFT, MOVE_RIGHT, ROW_UP, ROW_DOWN, ROW_COLOR,
		DRAG_HANDLE, SELECT_ALL, ADD_ROW, BOARD_COPY, BOARD_PASTE, BOARD_CLEAR, NONE,
		ARROW_UP, ARROW_DOWN, ARROW_LEFT, ARROW_RIGHT, ARROW_LEFT_UP, ARROW_RIGHT_UP,
		ARROW_LEFT_DOWN, ARROW_RIGHT_DOWN
	}

	private CRTEditorIcons() {
	}

	public static boolean draw(@Nullable CRTEditorWidgets.Ctx context, @Nullable Icon icon, int x, int y, State state) {
		if (context == null || context.graphics == null || icon == null) {
			return false;
		}
		final int cell = icon.ordinal() * VARIANTS + variant(state == null ? State.NORMAL : state);
		final int col = cell % GRID;
		final int row = cell / GRID;
		try {
			// Reset the shader colour so the icon is not tinted by the previous draw call.
			//? if <1.17 {
			/*RenderSystem.color4f(1.0F, 1.0F, 1.0F, 1.0F);
			*///?} else {
			RenderSystem.setShaderColor(1.0F, 1.0F, 1.0F, 1.0F);
			//?}
			final GuiDrawing drawing = new GuiDrawing(context.graphics);
			drawing.beginDrawingTexture(TEXTURE);
			drawing.drawTexture(x, y, x + SIZE, y + SIZE, col / (float) GRID, row / (float) GRID,
					(col + 1) / (float) GRID, (row + 1) / (float) GRID);
			drawing.finishDrawingTexture();
			return true;
		} catch (Throwable ignored) {
			return false;
		}
	}

	public static boolean drawIn(@Nullable CRTEditorWidgets.Ctx context, @Nullable Icon icon,
			int x, int y, int width, int height, State state) {
		return context != null && icon != null && draw(context, icon,
				x + (width - SIZE) / 2, y + (height - SIZE) / 2, state);
	}

	public static boolean drawCentered(@Nullable CRTEditorWidgets.Ctx context, @Nullable Icon icon,
			int centerX, int centerY, State state) {
		return draw(context, icon, centerX - SIZE / 2, centerY - SIZE / 2, state);
	}

	public static State state(boolean enabled, boolean highlighted, boolean danger) {
		if (!enabled) {
			return State.DISABLED;
		}
		if (danger && highlighted) {
			return State.DANGER;
		}
		return highlighted ? State.ACTIVE : State.NORMAL;
	}

	private static int variant(State state) {
		final int base = CRTEditorTheme.isDarkMode() ? 4 : 0;
		switch (state) {
			case ACTIVE: return base + 1;
			case DISABLED: return base + 2;
			case DANGER: return base + 3;
			default: return base;
		}
	}
}
