package com.Nanbin.client.Render;

import com.Nanbin.client.CRTRailwaySignEditor.render.CRTSignDataResolver;
import com.Nanbin.client.CRTRailwaySignEditor.render.CRTJsLayoutBake;
import com.Nanbin.client.CRTRailwaySignEditor.render.CRTSignLayoutPainter;
import com.Nanbin.client.JavaScriptSupport.JSSignTextureBaker;
import com.Nanbin.signage.crt.CRTSignElement;
import com.Nanbin.signage.crt.CRTSignLayout;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import org.jetbrains.annotations.Nullable;
import java.util.List;

/**
 * 把 {@link CRTSignLayout}（网页编辑器式的自由布局，设计像素）画到方块牌面上。
 *
 * <p><b>4.1 实现方式（与 4.0 的简化版不同，重要）：</b>4.0 这里用的是「按文本长度分权重」
 * 的简化几何（{@code elementRect}），与编辑器的真实排版不一致——会出现「编辑器里好看、
 * 世界里挤成一团」。现在世界渲染改为：</p>
 * <ol>
 *   <li>调用 {@link CRTSignLayoutPainter#layout} 得到与编辑器完全相同的布局帧；</li>
 *   <li>调用 {@link CRTSignLayoutPainter#bake} 烘焙成一张贴图（编辑器预览用的也是这张）；</li>
 *   <li>把这张贴图铺满牌面平面。</li>
 * </ol>
 * 于是「编辑器预览 == 世界渲染」是同一份几何 + 同一张贴图的必然结果，
 * 而不是两套代码碰巧画得像。烘焙按（布局 JSON 哈希）缓存，稳态下每帧只是一次贴图查询。
 *
 * <p><b>几何约定</b>（由调用方在矩阵栈上摆好）：原点在内容左上角，x 向右、y 向下；
 * {@code plateWidth}/{@code plateHeight} 是这块平面在世界单位下的真实尺寸。</p>
 */
public final class CRTSignLayoutRenderer {

	/** 世界渲染用的 MTR 数据解析（线路名/编号、站名、出口等；内部有 1 秒缓存）。 */
	private static final CRTSignDataResolver WORLD_DATA = new CRTSignDataResolver(null);

	/** 已经打印过「世界渲染路径」的牌（每块牌只打印一次）。 */
	private static final java.util.Set<String> REPORTED_WORLD_RENDER = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

	private CRTSignLayoutRenderer() {
	}

	/**
	 * 在调用方已摆好的牌面平面上画出整块布局。
	 *
	 * @param plateWidth  牌面内容宽度（世界单位）：铁路牌 = 格数 × 0.5，墙挂牌 = 方块数 × 1.0
	 * @param plateHeight 牌面内容高度（世界单位）：两者都是 0.5
	 */
	public static void render(MatrixStack matrices, VertexConsumerProvider vertexConsumers,
			float plateWidth, float plateHeight, CRTSignLayout layout, int light) {
		render(matrices, vertexConsumers, plateWidth, plateHeight, layout, Direction.NORTH,
				layout == null ? 1 : Math.max(1, layout.signCells()), BlockPos.ORIGIN, light);
	}

	/**
	 * 同上，但带上方块位置、朝向与实际格数。
	 *
	 * <p>JS 整牌样式必须知道这三样：{@code pos} 作为烘焙缓存键（同一脚本在不同牌上内容不同）、
	 * {@code facing} 让按朝向画箭头的脚本两边一致、{@code cells} 决定 JS 贴图宽高比
	 * （= 格数 : 1，与牌面 {@code plateWidth:plateHeight} 相同）。</p>
	 */
	public static void render(MatrixStack matrices, VertexConsumerProvider vertexConsumers,
			float plateWidth, float plateHeight, CRTSignLayout layout, Direction facing, int cells,
			BlockPos pos, int light) {
		if (layout == null || plateWidth <= 0.0F || plateHeight <= 0.0F) {
			return;
		}
		// 世界侧必须走实体顶点格式的自发光层（GUI 纹理管线会把 1~2px 细笔画抹平）
		final SignDrawing.QuadSink sink = SignDrawing.world(matrices, vertexConsumers, facing);
		final String cacheKey = "crt_world:" + (pos == null ? "origin" : pos.toShortString());
		final String json = layout.toJson();
		final int hash = json == null ? 0 : json.hashCode();

		JSSignTextureBaker.Baked baked = null;
		try {
			if (CRTJsLayoutBake.isJsStyle(layout)) {
				// 整牌由 JS 脚本渲染：脚本必须烘焙成贴图（脚本绘制原语在离屏画布上执行，
				// 不会碰 MainRenderer 的延后队列，见 JSDrawContext 的画布分流）。
				baked = CRTJsLayoutBake.bake(layout, WORLD_DATA, cacheKey + ":" + facing.asRotation(), hash, facing, cells);
			} else {
				baked = CRTSignLayoutPainter.bake(layout, WORLD_DATA, cacheKey, hash);
			}
		} catch (Throwable e) {
			// 烘焙失败（贴图过大 / 字体缺失 / 脚本报错）：退化为纯底色，至少不会让整块牌消失
			com.Nanbin.Init.LOGGER.warn("CRT sign bake failed at {} (jsStyle={})", cacheKey, layout.hasJsStyle(), e);
		}

		if (REPORTED_WORLD_RENDER.add(cacheKey)) {
			int elements = 0;
			for (final CRTSignLayout.Row row : layout.rows) {
				elements += row.elements.size();
			}
			com.Nanbin.Init.LOGGER.info("CRT world render {}: path={} elements={} baked={}",
					cacheKey, CRTJsLayoutBake.isJsStyle(layout) ? "js-style" : "layout", elements, baked != null);
		}
		if (baked == null) {
			com.Nanbin.Init.LOGGER.warn("CRT world render {}: bake returned null, drawing a flat plate instead", cacheKey);
			SignDrawing.rect(sink, 0.0F, 0.0F, plateWidth, plateHeight, plateColor(layout), light);
			return;
		}
		// 烘焙贴图的内容比例 = 牌面宽高比（布局在保存前已 normalizeGeometry；JS 样式按格数烘焙），直接铺满
		sink.quad(baked.identifier, 0.0F, 0.0F, plateWidth, plateHeight, 0.0F, 0.0F, 1.0F, 1.0F, 0xFFFFFFFF, light, false);
	}

	/** 牌面底色（布局未设置时用不透明深灰）。 */
	public static int plateColor(@Nullable CRTSignLayout layout) {
		final Integer background = layout == null ? null : layout.backgroundColor;
		return (background == null ? 0xFF313131 : background) | 0xFF000000;
	}

	// ─── 保留的只读工具（旧界面/调试用；世界渲染已不再用权重几何） ──────────

	/**
	 * 元素在设计像素空间里的矩形：{x, y, width, height}。
	 *
	 * <p>这是 4.0 简化版的「按文本长度分权重」几何，<b>仅供调试/兼容调用</b>；
	 * 真正的排版以 {@link CRTSignLayoutPainter#layout} 为准。</p>
	 */
	public static float[] elementRect(CRTSignLayout layout, int rowIndex, int elementIndex) {
		if (layout == null || rowIndex < 0 || rowIndex >= layout.rows.size()) {
			return new float[]{0, 0, 1, 1};
		}
		final CRTSignLayout.Row row = layout.rows.get(rowIndex);
		if (row == null || elementIndex < 0 || elementIndex >= row.elements.size()) {
			return new float[]{0, 0, 1, 1};
		}
		final float rowHeight = Math.max(1, layout.rowHeight);
		final float rowWidth = Math.max(1, layout.width);
		float totalWeight = 0;
		for (final CRTSignElement element : row.elements) {
			totalWeight += weight(element);
		}
		final float scale = totalWeight > 0 ? rowWidth / totalWeight : rowWidth;
		float cursor = 0;
		for (int i = 0; i < elementIndex; i++) {
			cursor += weight(row.elements.get(i)) * scale;
		}
		final float width = weight(row.elements.get(elementIndex)) * scale;
		return new float[]{cursor, rowIndex * rowHeight, width, rowHeight};
	}

	/** 元素在行内的相对宽度权重（调试用）。 */
	public static float weight(CRTSignElement element) {
		if (element == null) {
			return 1;
		}
		if (element.type == com.Nanbin.signage.crt.CRTSignElementType.SPACE) {
			return Math.max(0.1F, element.widthRatio);
		}
		final int length = Math.max(displayText(element).length(), 2);
		return Math.min(5.0F, Math.max(1.0F, 0.6F + length * 0.45F));
	}

	/** 元素在未绑定数据时的字面文本（调试/兜底用）。 */
	public static String displayText(CRTSignElement element) {
		if (element == null) {
			return "";
		}
		return switch (element.type) {
			case BILINGUAL_TEXT, SMALL_BILINGUAL_TEXT -> joinNonEmpty(element.textZh, element.textEn);
			case BIG_NUMBER, TEXT_LINE -> joinNonEmpty(element.text, element.textEn);
			case NUMBER_LINE -> numberLineText(element);
			case ENTRANCE, EXIT, EXIT_INFO -> element.code == null ? "" : element.code;
			case BILINGUAL_GRID -> element.bilingualItems.isEmpty() ? ""
					: element.bilingualItems.get(0).zh + (element.bilingualItems.get(0).en.isEmpty() ? "" : " / " + element.bilingualItems.get(0).en);
			case SPACE, ARROW, ICON -> "";
			case ROUTE_INFO -> joinNonEmpty(element.textZh, element.textEn);
		};
	}

	private static String joinNonEmpty(String a, String b) {
		final String left = a == null ? "" : a;
		final String right = b == null ? "" : b;
		if (left.isEmpty()) {
			return right;
		}
		return right.isEmpty() ? left : left + " / " + right;
	}

	private static String numberLineText(CRTSignElement element) {
		final StringBuilder builder = new StringBuilder();
		for (final CRTSignElement.LineItem line : element.lines) {
			if (builder.length() > 0) {
				builder.append(' ');
			}
			builder.append(line.number == null ? "" : line.number);
		}
		return builder.toString();
	}
}
