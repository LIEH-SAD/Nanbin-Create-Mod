package com.Nanbin.client.Screen;

import com.Nanbin.client.Render.CRTSignLayoutRenderer;
import com.Nanbin.packet.PacketUpdateCRTSignLayout;
import com.Nanbin.signage.crt.CRTSignElement;
import com.Nanbin.signage.crt.CRTSignElementType;
import com.Nanbin.signage.crt.CRTSignHistory;
import com.Nanbin.signage.crt.CRTSignLayout;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * CRT 导视牌布局编辑器（1.21.1 原版界面，不依赖 elementa）。
 *
 * <p>编辑对象是 {@link CRTSignLayout}：一块牌由若干「行」组成，每行若干「元素」，
 * 元素按行内权重横向排布。界面分三块：</p>
 * <ul>
 *     <li><b>预览</b>：上方画布，按 {@link CRTSignLayoutRenderer#elementRect} 与牌面同一套几何绘制，
 *     点一下就选中对应元素（与最终渲染完全同源，避免「预览好看、落地变形」）；</li>
 *     <li><b>属性</b>：类型循环切换、文本、编号、颜色（#RRGGBB）、字号；</li>
 *     <li><b>结构</b>：新增/删除元素、元素换行、撤销/重做、保存。</li>
 * </ul>
 *
 * <p>保存时把布局 JSON 通过 {@link PacketUpdateCRTSignLayout} 发给服务端，写进方块实体的
 * {@code crt_sign_layout}，服务端再同步回客户端，牌面立刻按新布局渲染。</p>
 */
public class CRTSignLayoutScreen extends Screen {

	private static final int PREVIEW_HEIGHT = 90;
	private static final int PREVIEW_MARGIN = 16;
	private static final int ROW_HEIGHT = 20;

	private final BlockPos signPos;
	private final int cellCount;
	private final CRTSignHistory history = new CRTSignHistory();

	private CRTSignLayout layout;
	private final List<CRTSignElement> flatElements = new ArrayList<>();
	private int selectedIndex = -1;

	private TextFieldWidget textField;
	private TextFieldWidget colorField;
	private TextFieldWidget codeField;
	private TextFieldWidget scaleField;
	/** 刷新字段时抑制 setText 触发的写回，避免把「显示用的合并文本」写回元素。 */
	private boolean refreshing;
	private ButtonWidget typeButton;

	public CRTSignLayoutScreen(BlockPos signPos, int cellCount, CRTSignLayout layout) {
		super(Text.literal("CRT 导视牌编辑器"));
		this.signPos = signPos;
		this.cellCount = Math.max(1, cellCount);
		this.layout = layout == null ? CRTSignLayout.createBlank(this.cellCount) : layout;
		this.layout.normalizeGeometry(this.cellCount);
		rebuildFlatList();
	}

	@Override
	protected void init() {
		final int panelTop = PREVIEW_MARGIN + 18 + PREVIEW_HEIGHT + 12;
		final int left = PREVIEW_MARGIN;
		final int fieldWidth = 90;

		int x = left;
		addDrawableChild(ButtonWidget.builder(Text.literal("+ 元素"), b -> addElement())
				.dimensions(x, panelTop, 62, ROW_HEIGHT).build());
		x += 66;
		addDrawableChild(ButtonWidget.builder(Text.literal("删除"), b -> deleteElement())
				.dimensions(x, panelTop, 46, ROW_HEIGHT).build());
		x += 50;
		addDrawableChild(ButtonWidget.builder(Text.literal("左移"), b -> moveInRow(-1))
				.dimensions(x, panelTop, 46, ROW_HEIGHT).build());
		x += 50;
		addDrawableChild(ButtonWidget.builder(Text.literal("右移"), b -> moveInRow(1))
				.dimensions(x, panelTop, 46, ROW_HEIGHT).build());
		x += 50;
		addDrawableChild(ButtonWidget.builder(Text.literal("换行"), b -> moveToNextRow())
				.dimensions(x, panelTop, 46, ROW_HEIGHT).build());
		x += 50;
		addDrawableChild(ButtonWidget.builder(Text.literal("+ 行"), b -> addRow())
				.dimensions(x, panelTop, 46, ROW_HEIGHT).build());

		final int secondTop = panelTop + ROW_HEIGHT + 6;
		typeButton = ButtonWidget.builder(Text.literal(typeLabel()), b -> cycleType())
				.dimensions(left, secondTop, 110, ROW_HEIGHT).build();
		addDrawableChild(typeButton);

		textField = new TextFieldWidget(this.textRenderer, left + 114, secondTop, Math.max(60, this.width - left - 114 - PREVIEW_MARGIN), ROW_HEIGHT,
				Text.literal("文本"));
		textField.setMaxLength(64);
		textField.setChangedListener(value -> onTextChanged());
		addDrawableChild(textField);

		final int thirdTop = secondTop + ROW_HEIGHT + 6;
		colorField = new TextFieldWidget(this.textRenderer, left, thirdTop, fieldWidth, ROW_HEIGHT, Text.literal("颜色"));
		colorField.setMaxLength(9);
		colorField.setChangedListener(value -> onColorChanged());
		addDrawableChild(colorField);

		codeField = new TextFieldWidget(this.textRenderer, left + fieldWidth + 8, thirdTop, 60, ROW_HEIGHT, Text.literal("编号"));
		codeField.setMaxLength(8);
		codeField.setChangedListener(value -> onCodeChanged());
		addDrawableChild(codeField);

		scaleField = new TextFieldWidget(this.textRenderer, left + fieldWidth + 76, thirdTop, 50, ROW_HEIGHT, Text.literal("字号"));
		scaleField.setMaxLength(6);
		scaleField.setChangedListener(value -> onScaleChanged());
		addDrawableChild(scaleField);

		final int bottom = this.height - 28;
		int bx = left;
		addDrawableChild(ButtonWidget.builder(Text.literal("撤销"), b -> undo())
				.dimensions(bx, bottom, 50, ROW_HEIGHT).build());
		bx += 54;
		addDrawableChild(ButtonWidget.builder(Text.literal("重做"), b -> redo())
				.dimensions(bx, bottom, 50, ROW_HEIGHT).build());
		bx += 54;
		addDrawableChild(ButtonWidget.builder(Text.literal("上一个"), b -> select(+1))
				.dimensions(bx, bottom, 56, ROW_HEIGHT).build());
		bx += 60;
		addDrawableChild(ButtonWidget.builder(Text.literal("下一个"), b -> select(-1))
				.dimensions(bx, bottom, 56, ROW_HEIGHT).build());
		addDrawableChild(ButtonWidget.builder(Text.literal("保存"), b -> save())
				.dimensions(this.width - PREVIEW_MARGIN - 110, bottom, 52, ROW_HEIGHT).build());
		addDrawableChild(ButtonWidget.builder(Text.literal("关闭"), b -> close())
				.dimensions(this.width - PREVIEW_MARGIN - 54, bottom, 54, ROW_HEIGHT).build());

		refreshFields();
	}

	@Override
	public boolean shouldPause() {
		return false;
	}

	// ─── 渲染 ────────────────────────────────────────────────────────

	@Override
	public void render(DrawContext context, int mouseX, int mouseY, float delta) {
		super.render(context, mouseX, mouseY, delta);
		context.drawText(this.textRenderer, this.title, PREVIEW_MARGIN, 6, 0xFFFFFF, false);
		context.drawText(this.textRenderer,
				Text.literal("格数 " + cellCount + " · 元素 " + flatElements.size() + (selectedIndex >= 0 ? " · 已选中 #" + (selectedIndex + 1) : "")),
				PREVIEW_MARGIN, 20, 0xAAAAAA, false);
		drawPreview(context, mouseX, mouseY);
		drawElementList(context);
	}

	private void drawPreview(DrawContext context, int mouseX, int mouseY) {
		final int boxX = PREVIEW_MARGIN;
		final int boxY = PREVIEW_MARGIN + 18;
		final int boxW = this.width - PREVIEW_MARGIN * 2;
		final int boxH = PREVIEW_HEIGHT;
		context.fill(boxX - 2, boxY - 2, boxX + boxW + 2, boxY + boxH + 2, 0xFF101010);
		context.fill(boxX, boxY, boxX + boxW, boxY + boxH, CRTSignLayoutRenderer.plateColor(layout));

		final float scale = boxW / (float) Math.max(1, layout.width);
		final float plateHeight = Math.min(boxH, Math.max(1, layout.layoutHeight()) * scale);

		for (int rowIndex = 0; rowIndex < layout.rows.size(); rowIndex++) {
			final CRTSignLayout.Row row = layout.rows.get(rowIndex);
			if (row == null) {
				continue;
			}
			for (int elementIndex = 0; elementIndex < row.elements.size(); elementIndex++) {
				final CRTSignElement element = row.elements.get(elementIndex);
				final float[] rect = CRTSignLayoutRenderer.elementRect(layout, rowIndex, elementIndex);
				final int x1 = boxX + Math.round(rect[0] * scale);
				final int x2 = boxX + Math.round((rect[0] + rect[2]) * scale);
				final int y1 = boxY + Math.round(rect[1] * scale);
				final int y2 = boxY + Math.round((rect[1] + rect[3]) * scale);
				if (element.backgroundColor != null) {
					context.fill(x1, y1, x2, y2, element.backgroundColor | 0xFF000000);
				}
				final String text = CRTSignLayoutRenderer.displayText(element);
				if (!text.isEmpty()) {
					final int textY = (y1 + y2) / 2 - 4;
					context.drawText(this.textRenderer, text, x1 + 2, textY, element.color | 0xFF000000, false);
				}
				if (isSelected(rowIndex, elementIndex)) {
					context.fill(x1, y1, x2, y1 + 1, 0xFFFF00);
					context.fill(x1, y2 - 1, x2, y2, 0xFFFF00);
					context.fill(x1, y1, x1 + 1, y2, 0xFFFF00);
					context.fill(x2 - 1, y1, x2, y2, 0xFFFF00);
				}
			}
		}
		// 选中元素在预览里的高亮框之外，再画一条「行分隔」提示
		context.fill(boxX, boxY + Math.round(plateHeight), boxX + boxW, boxY + Math.round(plateHeight) + 1, 0x66444444);
	}

	private void drawElementList(DrawContext context) {
		final int listTop = this.height - 28 - (Math.min(6, flatElements.size()) * 11) - 6;
		int y = listTop;
		for (int i = 0; i < flatElements.size() && i < 8; i++) {
			final CRTSignElement element = flatElements.get(i);
			final String line = (i + 1) + ". " + element.type.id + "  " + CRTSignLayoutRenderer.displayText(element);
			context.drawText(this.textRenderer, line, PREVIEW_MARGIN, y, i == selectedIndex ? 0xFFFF66 : 0xCCCCCC, false);
			y += 11;
		}
	}

	// ─── 选择 ────────────────────────────────────────────────────────

	@Override
	public boolean mouseClicked(double mouseX, double mouseY, int button) {
		if (super.mouseClicked(mouseX, mouseY, button)) {
			return true;
		}
		final int boxX = PREVIEW_MARGIN;
		final int boxY = PREVIEW_MARGIN + 18;
		final int boxW = this.width - PREVIEW_MARGIN * 2;
		if (mouseX < boxX || mouseX > boxX + boxW || mouseY < boxY || mouseY > boxY + PREVIEW_HEIGHT) {
			return false;
		}
		final float scale = boxW / (float) Math.max(1, layout.width);
		for (int rowIndex = 0; rowIndex < layout.rows.size(); rowIndex++) {
			final CRTSignLayout.Row row = layout.rows.get(rowIndex);
			if (row == null) {
				continue;
			}
			for (int elementIndex = 0; elementIndex < row.elements.size(); elementIndex++) {
				final float[] rect = CRTSignLayoutRenderer.elementRect(layout, rowIndex, elementIndex);
				final float x1 = boxX + rect[0] * scale;
				final float x2 = boxX + (rect[0] + rect[2]) * scale;
				final float y1 = boxY + rect[1] * scale;
				final float y2 = boxY + (rect[1] + rect[3]) * scale;
				if (mouseX >= x1 && mouseX <= x2 && mouseY >= y1 && mouseY <= y2) {
					final int flatIndex = flatIndexOf(rowIndex, elementIndex);
					if (flatIndex >= 0) {
						selectFlat(flatIndex);
						return true;
					}
				}
			}
		}
		return false;
	}

	private void select(int direction) {
		if (flatElements.isEmpty()) {
			return;
		}
		selectedIndex = selectedIndex < 0
				? (direction >= 0 ? 0 : flatElements.size() - 1)
				: Math.floorMod(selectedIndex + direction, flatElements.size());
		refreshFields();
	}

	private void selectFlat(int index) {
		selectedIndex = index;
		refreshFields();
	}

	private boolean isSelected(int rowIndex, int elementIndex) {
		return selectedIndex >= 0 && selectedIndex == flatIndexOf(rowIndex, elementIndex);
	}

	private int flatIndexOf(int rowIndex, int elementIndex) {
		int index = 0;
		for (int r = 0; r < layout.rows.size(); r++) {
			final CRTSignLayout.Row row = layout.rows.get(r);
			if (row == null) {
				continue;
			}
			for (int e = 0; e < row.elements.size(); e++) {
				if (r == rowIndex && e == elementIndex) {
					return index;
				}
				index++;
			}
		}
		return -1;
	}

	private void rebuildFlatList() {
		flatElements.clear();
		for (final CRTSignLayout.Row row : layout.rows) {
			if (row != null) {
				flatElements.addAll(row.elements);
			}
		}
		if (selectedIndex >= flatElements.size()) {
			selectedIndex = flatElements.size() - 1;
		}
	}

	private CRTSignElement selected() {
		return selectedIndex >= 0 && selectedIndex < flatElements.size() ? flatElements.get(selectedIndex) : null;
	}

	// ─── 属性同步 ────────────────────────────────────────────────────

	private void refreshFields() {
		refreshing = true;
		try {
			refreshFieldsInternal();
		} finally {
			refreshing = false;
		}
	}

	private void refreshFieldsInternal() {
		final CRTSignElement element = selected();
		if (typeButton != null) {
			typeButton.setMessage(Text.literal(typeLabel()));
		}
		if (textField != null) {
			textField.setSuggestion(element == null ? "先选中元素" : "");
			textField.setText(element == null ? "" : CRTSignLayoutRenderer.displayText(element));
		}
		if (colorField != null) {
			colorField.setText(element == null ? "" : String.format(Locale.ROOT, "%06X", element.color & 0xFFFFFF));
		}
		if (codeField != null) {
			codeField.setText(element == null || element.code == null ? "" : element.code);
		}
		if (scaleField != null) {
			scaleField.setText(element == null ? "" : String.format(Locale.ROOT, "%.2f", element.textScale));
		}
	}

	private void onTextChanged() {
		if (refreshing) {
			return;
		}
		final CRTSignElement element = selected();
		if (element == null || textField == null) {
			return;
		}
		final String value = textField.getText();
		switch (element.type) {
			case BILINGUAL_TEXT, SMALL_BILINGUAL_TEXT -> element.textZh = value;
			case BILINGUAL_GRID -> {
				if (element.bilingualItems.isEmpty()) {
					element.bilingualItems.add(new CRTSignElement.BilingualItem(value, ""));
				} else {
					element.bilingualItems.get(0).zh = value;
				}
			}
			case BIG_NUMBER, TEXT_LINE, ROUTE_INFO -> element.text = value;
			default -> element.text = value;
		}
	}

	private void onColorChanged() {
		if (refreshing) {
			return;
		}
		final CRTSignElement element = selected();
		if (element == null || colorField == null) {
			return;
		}
		final Integer rgb = parseHex(colorField.getText());
		if (rgb != null) {
			element.color = 0xFF000000 | rgb;
		}
	}

	private void onCodeChanged() {
		if (refreshing) {
			return;
		}
		final CRTSignElement element = selected();
		if (element == null || codeField == null) {
			return;
		}
		element.code = codeField.getText();
	}

	private void onScaleChanged() {
		if (refreshing) {
			return;
		}
		final CRTSignElement element = selected();
		if (element == null || scaleField == null) {
			return;
		}
		try {
			element.textScale = Math.max(0.4F, Math.min(2.0F, Float.parseFloat(scaleField.getText())));
		} catch (NumberFormatException ignored) {
		}
	}

	private static Integer parseHex(String value) {
		if (value == null) {
			return null;
		}
		final String cleaned = value.trim().replace("#", "");
		try {
			return (int) (Long.parseLong(cleaned, 16) & 0xFFFFFF);
		} catch (NumberFormatException ignored) {
			return null;
		}
	}

	/** 循环切换元素类型（保留可保留的文本/编号，其余按类型默认值重建）。 */
	private void cycleType() {
		final CRTSignElement element = selected();
		if (element == null) {
			return;
		}
		history.push(layout, "type");
		final CRTSignElementType[] values = CRTSignElementType.values();
		final CRTSignElementType next = values[(element.type.ordinal() + 1) % values.length];
		final String keepText = element.text;
		final String keepCode = element.code;
		element.applyDefaults(next);
		if (keepText != null && !keepText.isEmpty() && element.text.isEmpty()) {
			element.text = keepText;
		}
		if (keepCode != null && !keepCode.isEmpty()) {
			element.code = keepCode;
		}
		refreshFields();
	}

	private String typeLabel() {
		final CRTSignElement element = selected();
		return element == null ? "类型: -" : "类型: " + element.type.id;
	}

	// ─── 结构操作 ────────────────────────────────────────────────────

	private void addElement() {
		history.push(layout, "add");
		final int rowIndex = selectedIndex >= 0 && selected() != null
				? indexOfRowContaining(selected()) : 0;
		final CRTSignLayout.Row row = layout.rows.isEmpty() ? null : layout.rows.get(Math.max(0, Math.min(layout.rows.size() - 1, rowIndex)));
		if (row == null) {
			layout.rows.add(new CRTSignLayout.Row());
		}
		final CRTSignLayout.Row target = layout.rows.get(Math.max(0, Math.min(layout.rows.size() - 1, rowIndex)));
		final CRTSignElement element = new CRTSignElement(CRTSignElementType.BILINGUAL_TEXT);
		target.elements.add(element);
		rebuildFlatList();
		selectedIndex = flatIndexOf(layout.rows.indexOf(target), target.elements.size() - 1);
		refreshFields();
	}

	private void deleteElement() {
		final CRTSignElement element = selected();
		if (element == null) {
			return;
		}
		history.push(layout, "delete");
		for (final CRTSignLayout.Row row : layout.rows) {
			if (row.elements.remove(element)) {
				break;
			}
		}
		rebuildFlatList();
		refreshFields();
	}

	private void moveInRow(int direction) {
		final CRTSignElement element = selected();
		if (element == null) {
			return;
		}
		for (final CRTSignLayout.Row row : layout.rows) {
			final int index = row.elements.indexOf(element);
			if (index >= 0) {
				final int target = index + direction;
				if (target >= 0 && target < row.elements.size()) {
					history.push(layout, "move");
					row.elements.remove(index);
					row.elements.add(target, element);
					rebuildFlatList();
					selectedIndex = flatIndexOf(layout.rows.indexOf(row), target);
					refreshFields();
				}
				return;
			}
		}
	}

	private void moveToNextRow() {
		final CRTSignElement element = selected();
		if (element == null) {
			return;
		}
		for (int r = 0; r < layout.rows.size(); r++) {
			final CRTSignLayout.Row row = layout.rows.get(r);
			if (row.elements.remove(element)) {
				history.push(layout, "row");
				if (r + 1 >= layout.rows.size()) {
					layout.rows.add(new CRTSignLayout.Row());
				}
				final CRTSignLayout.Row next = layout.rows.get(r + 1);
				next.elements.add(element);
				rebuildFlatList();
				selectedIndex = flatIndexOf(r + 1, next.elements.size() - 1);
				refreshFields();
				return;
			}
		}
	}

	private int indexOfRowContaining(CRTSignElement element) {
		for (int r = 0; r < layout.rows.size(); r++) {
			if (layout.rows.get(r).elements.contains(element)) {
				return r;
			}
		}
		return 0;
	}

	private void addRow() {
		history.push(layout, "row");
		layout.rows.add(new CRTSignLayout.Row());
		layout.normalizeGeometry(cellCount);
	}

	private void undo() {
		final CRTSignLayout previous = history.undo(layout);
		if (previous != null) {
			layout = previous;
			layout.normalizeGeometry(cellCount);
			rebuildFlatList();
			refreshFields();
		}
	}

	private void redo() {
		final CRTSignLayout next = history.redo(layout);
		if (next != null) {
			layout = next;
			layout.normalizeGeometry(cellCount);
			rebuildFlatList();
			refreshFields();
		}
	}

	private void save() {
		layout.normalizeGeometry(cellCount);
		final String json = layout.toJson();
		// 先写客户端本体：关闭界面后牌面立刻按新布局渲染，不必等网络回包
		final net.minecraft.client.MinecraftClient client = net.minecraft.client.MinecraftClient.getInstance();
		if (client != null && client.world != null) {
			final net.minecraft.block.entity.BlockEntity blockEntity = client.world.getBlockEntity(signPos);
			if (blockEntity instanceof com.Nanbin.Registry.RegBlock.BlockCRTRailwaySignWall1.BlockEntity wallSign) {
				wallSign.setSignLayoutLocal(json);
			} else if (blockEntity instanceof com.Nanbin.Registry.RegBlock.BlockCRTRailwaySign.BlockEntityCRTRailwaySign railwaySign) {
				railwaySign.setSignLayoutLocal(json);
			}
		}
		com.Nanbin.mapping.Registry.sendPacketToServer(new PacketUpdateCRTSignLayout(signPos, json));
		close();
	}
}
