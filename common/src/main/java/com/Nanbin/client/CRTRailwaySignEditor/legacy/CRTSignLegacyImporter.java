package com.Nanbin.client.CRTRailwaySignEditor.legacy;

import com.Nanbin.client.JavaScriptSupport.JSSignConfig;
import com.Nanbin.client.JavaScriptSupport.JSSignEngine;
import com.Nanbin.signage.crt.CRTSignElement;
import com.Nanbin.signage.crt.CRTSignElementType;
import com.Nanbin.signage.crt.CRTSignLayout;
import org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongAVLTreeSet;

import org.jetbrains.annotations.Nullable;
import java.util.List;

/**
 * 旧存档（MTR 格子 signIds + selectedIds）→ 新自由布局 {@link CRTSignLayout} 的一次性转换。
 *
 * <p>老指示牌没有布局 JSON 时，编辑界面打开前先转换一次，让玩家可以继续用新编辑器修改，
 * 渲染端仍然在"没有布局"时走旧的格子渲染，所以不打开编辑器也不会改变外观。</p>
 *
 * <p>规则：每格 256px（一个设计格）；空白格跳过（不生成 space 占位，避免预览区出现默认空白占位）；已知的文本/线路/出口标志转成对应元素类型
 * 并带上 MTR 数据绑定；「图标 + 文字」标志（{@code customText} 非空）拆成
 * 图标元素 + 双语文字元素（见 {@link CRTSignWithText}）；其余（箭头、设施图标等）转成 icon 元素，
 * 值直接存 signs.json 的标志 id。</p>
 */
public final class CRTSignLegacyImporter {

	private CRTSignLegacyImporter() {
	}

	/**
	 * 转换一张旧指示牌。
	 *
	 * @param signIds     每格标志 id（可含 null）
	 * @param selectedIds 旧界面的数据选择（线路颜色 / 车站 / 出口 id）
	 * @param routeNumber 线路编号获取（颜色 -> 编号），可为 null
	 */
	public static CRTSignLayout convert(@Nullable String[] signIds, @Nullable LongAVLTreeSet selectedIds, @Nullable java.util.function.LongFunction<String> routeNumber) {
		final CRTSignLayout layout = new CRTSignLayout();
		layout.rows.clear();
		final CRTSignLayout.Row row = new CRTSignLayout.Row();
		layout.rows.add(row);
		final int cellCount = signIds == null ? 0 : signIds.length;
		layout.width = Math.max(CRTSignLayout.GRID_SIZE, Math.max(1, cellCount) * CRTSignLayout.GRID_SIZE);
		layout.rowHeight = CRTSignLayout.GRID_SIZE;
		final LongAVLTreeSet selection = selectedIds == null ? new LongAVLTreeSet() : selectedIds;

		// JS 整牌样式：旧数据里第 0 格是 crt_js_style_<scriptId> 标记，直接转成布局的 JS 样式模式
		if (JSSignConfig.hasJSStyle(signIds)) {
			final String scriptId = JSSignConfig.getStyleScriptId(signIds);
			if (scriptId != null) {
				layout.jsStyleId = scriptId;
				layout.jsSelectedIds.addAll(selection);
				return layout;
			}
		}

		for (int i = 0; i < cellCount; i++) {
			convertCellInto(row.elements, signIds[i], selection, routeNumber, i, cellCount);
		}
		return layout;
	}

	/**
	 * 把一格旧的 signId 转成元素并追加到 {@code out}。
	 *
	 * <p>可能产生 1 个元素，也可能产生 2 个：「图标 + 文字」标志（signs.json / crt_signs.json
	 * 里 customText 非空的项）会拆成 ICON + BILINGUAL_TEXT，见 {@link CRTSignWithText}。</p>
	 */
	private static void convertCellInto(List<CRTSignElement> out, @Nullable String signId, LongAVLTreeSet selectedIds, @Nullable java.util.function.LongFunction<String> routeNumber, int cell, int cellCount) {
		if (signId == null || signId.isEmpty()) {
			// 空白格：不再生成 space 占位元素（编辑器预览区不出现默认空白占位，内容按实际元素顺延）
			return;
		}

		if (isRouteNumberV2(signId)) {
			final CRTSignElement element = new CRTSignElement(CRTSignElementType.NUMBER_LINE);
			element.align = signId.endsWith("_flipped") ? CRTSignElement.TextAlign.RIGHT : CRTSignElement.TextAlign.LEFT;
			element.binding = CRTSignElement.DataBinding.ROUTE_LINES;
			element.bindingIds.addAll(selectedIds);
			if (element.bindingIds.isEmpty()) {
				element.binding = CRTSignElement.DataBinding.NONE;
			}
			out.add(element);
			return;
		}

		if (signId.startsWith("crt_route_number")) {
			final CRTSignElement element = new CRTSignElement(CRTSignElementType.BIG_NUMBER);
			element.binding = CRTSignElement.DataBinding.ROUTE_NUMBER;
			element.bindingIds.addAll(selectedIds);
			if (element.bindingIds.isEmpty()) {
				element.binding = CRTSignElement.DataBinding.NONE;
				element.text = "1";
			}
			out.add(element);
			return;
		}

		if (signId.startsWith("crt_station_name")) {
			final CRTSignElement element = new CRTSignElement(CRTSignElementType.BILINGUAL_TEXT);
			element.binding = CRTSignElement.DataBinding.STATION;
			element.bindingIds.addAll(selectedIds);
			if (element.bindingIds.isEmpty()) {
				element.binding = CRTSignElement.DataBinding.NONE;
			}
			out.add(element);
			return;
		}

		if (signId.startsWith("nanbin_custom_text")) {
			final String customText = JSSignEngine.readCustomText(selectedIds);
			final CRTSignElement element = new CRTSignElement(CRTSignElementType.BILINGUAL_TEXT);
			final String[] parts = customText.isEmpty() ? new String[0] : customText.split("\\|", -1);
			element.textZh = parts.length > 0 ? parts[0] : "";
			element.textEn = parts.length > 1 ? parts[1] : "";
			out.add(element);
			return;
		}

		// 「图标 + 文字」牌：文字是标志内容的一部分，必须一起转成元素，否则编辑器里会丢字。
		// 放在 crt_exit_ 分支之前，避免 crt_exit_up_with_text 之类被误判成数据绑定的出口元素。
		final java.util.List<CRTSignElement> textSign = CRTSignWithText.expand(signId);
		if (textSign != null) {
			out.addAll(textSign);
			return;
		}

		if (signId.startsWith("crt_exit_")) {
			final CRTSignElement element = new CRTSignElement(CRTSignElementType.EXIT);
			element.binding = CRTSignElement.DataBinding.EXIT;
			element.bindingIds.addAll(selectedIds);
			if (element.bindingIds.isEmpty()) {
				element.binding = CRTSignElement.DataBinding.NONE;
			}
			element.align = signId.contains("_flipped") ? CRTSignElement.TextAlign.RIGHT : CRTSignElement.TextAlign.LEFT;
			out.add(element);
			return;
		}

		// 其它一律当作图标（值存 signs.json 标志 id，渲染端直接取其贴图）
		final CRTSignElement icon = new CRTSignElement(CRTSignElementType.ICON);
		icon.setIcon(signId);
		icon.rotation = 0;
		if (signId.startsWith("nanbin_arrow")) {
			// 旧箭头标志的翻转/方向已包含在贴图里，无需旋转
			icon.rotation = 0;
		}
		out.add(icon);
	}

	/**
	 * 是否 MTR 4.0 的「线路名 V2」格子（{@code crt_route_name} / {@code crt_route_name_flipped}）。
	 *
	 * <p>目标侧 {@code RenderCRTRailwaySign.isRouteNumberV2} 目前是 private（MTR3 旧实现），这里按同一判断内联；
	 * 等渲染包（P4）移植 MTR4 版 {@code RenderCRTRailwaySign} 后可改回调用。</p>
	 */
	private static boolean isRouteNumberV2(@Nullable String signId) {
		return "crt_route_name".equals(signId) || "crt_route_name_flipped".equals(signId);
	}
}
