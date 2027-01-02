package com.Nanbin.client.Screen;

import com.Nanbin.client.JavaScriptSupport.JSSignEngine;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;

import java.util.Set;

/**
 * 自定义文本屏幕：既可供 JS 样式数据屏打开（把文本写入 selectedIds 供 getCustomText 读取），
 * 也可在普通指示牌编辑器中选中自定义文本指示牌时打开。
 */
public class CustomTextScreen extends Screen {

	private static final int FIELD_WIDTH = 200;
	private static final int FIELD_HEIGHT = 20;
	private static final int FIELD_MAX_LENGTH = 64;
	private static final int ARGB_WHITE = 0xFFFFFFFF;

	private static final long AUTO_SAVE_INTERVAL_MS = 120L;

	private final Screen parent;
	private final Set<Long> selectedIds;
	private final Runnable onSave;
	private final TextFieldWidget textField;
	private long lastAutoSaveMs;

	public CustomTextScreen(Screen parent, Set<Long> selectedIds, Runnable onSave) {
		super(Text.translatable("gui.nanbin.custom_text.title"));
		this.parent = parent;
		this.selectedIds = selectedIds;
		this.onSave = onSave;
		textField = new TextFieldWidget(textRenderer, 0, 0, FIELD_WIDTH, FIELD_HEIGHT, Text.translatable("gui.nanbin.custom_text.title"));
		textField.setMaxLength(FIELD_MAX_LENGTH);
	}

	@Override
	protected void init() {
		super.init();

		final int centerX = width / 2;
		textField.setX(centerX - FIELD_WIDTH / 2);
		textField.setY(40);
		textField.setText(JSSignEngine.readCustomText(selectedIds));
		textField.setChangedListener(text -> autoSave(false));
		addDrawableChild(textField);

		final ButtonWidget doneButton = ButtonWidget.builder(Text.translatable("gui.done"), button -> close()).dimensions(centerX - 90, 70, 180, 20).build();
		addDrawableChild(doneButton);
	}

	/** 编辑即自动保存（节流避免每敲一个字符都发包）。 */
	private void autoSave(boolean force) {
		final long now = System.currentTimeMillis();
		if (!force && now - lastAutoSaveMs < AUTO_SAVE_INTERVAL_MS) {
			return;
		}
		lastAutoSaveMs = now;
		JSSignEngine.writeCustomText(selectedIds, textField.getText());
		if (onSave != null) {
			onSave.run();
		}
	}

	@Override
	public void tick() {
		textField.tick();
	}

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		renderBackground(context);
		super.render(context, mouseX, mouseY, delta);
		context.drawCenteredTextWithShadow(textRenderer, Text.translatable("gui.nanbin.custom_text.title"), width / 2, 15, ARGB_WHITE);
	}

	@Override
	public void close() {
		autoSave(true);
		if (parent != null) {
			client.setScreen(parent);
		} else {
			super.close();
		}
	}

	@Override
	public boolean shouldPause() {
		return false;
	}
}