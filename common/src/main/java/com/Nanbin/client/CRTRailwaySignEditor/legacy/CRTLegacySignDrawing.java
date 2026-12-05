package com.Nanbin.client.CRTRailwaySignEditor.legacy;

import com.Nanbin.client.JavaScriptSupport.JSDrawSink;
import com.Nanbin.mapping.GraphicsHolder;
import org.mtr.client.CustomResourceLoader;
import org.mtr.render.StoredMatrixTransformations;
import org.mtr.resource.SignResource;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

import org.jetbrains.annotations.Nullable;

/**
 * 旧格数据（{@code signIds}）在编辑界面里的预览绘制 —— <b>MTR 4.1 适配版</b>。
 *
 * <p><b>与 1.20.1 实现的区别（重要）：</b>1.20.1 里这个类是「世界渲染 + 编辑预览」共用的绘制入口，
 * 它调用 {@code RenderRailwaySign.drawSign(matrices, ..., DrawTexture)}（MTR 3.6.3 的 API）。
 * MTR 4.1 把这条路彻底改掉了：</p>
 * <ul>
 *   <li>{@code RenderRailwaySign} 变成 final 薄壳，只委托 {@code SignResource.render}，
 *       {@code getSign}/{@code DrawTexture}/{@code getMaxWidth}/{@code drawSign} 全部不存在；</li>
 *   <li>逐格绘制的新入口是 {@code com.Nanbin.client.Render.RenderCRTRailwaySign.drawSignRow(...)} /
 *       {@code drawSignCellCrt(...)}，世界渲染器本身已经用它。</li>
 * </ul>
 *
 * <p>因此本类不再承担世界渲染（世界渲染由 {@link com.Nanbin.client.Render.RenderCRTRailwaySign}
 * 自己完成），只保留编辑界面里「旧存档没有布局、需要把 signIds 画出来给用户看」这一个用途：
 * 直接把每格的底色 + 标志贴图写进当前的 {@link JSDrawSink} 画布（由 {@code JSSignTextureBaker}
 * 提供），几何与 MTR 的格子约定一致（格宽 = {@code cellStep}，格高 = {@code cellSize}）。</p>
 *
 * <p><b>已知取舍：</b>MTR 的「四类动态标志」（出口字母 / 站台号 / 线路名 / 站名）在旧档预览里
 * 只显示其底图，不叠加 MTR 动态文字——那部分要 {@code SignResource.render} 与渲染缓冲，
 * 无法在离屏画布上稳定复现。用户一旦在编辑器里保存，牌面就会转成自由布局（走
 * {@code CRTSignLayoutPainter}），因此这条路径只影响「打开旧档还没保存」的瞬间预览。</p>
 */
public final class CRTLegacySignDrawing {

	private static final Identifier WHITE_TEXTURE = Identifier.of("mtr", "textures/block/white.png");

	private CRTLegacySignDrawing() {
	}

	/**
	 * 画布入口：调用前必须已设置 {@link JSDrawSink}（由 {@code JSSignTextureBaker} 设置）。
	 * 没有画布上下文时什么也不做（世界渲染不走这里）。
	 */
	public static void drawIntoCanvas(CRTLegacySignView view) {
		final JSDrawSink sink = JSDrawSink.current();
		if (sink == null || view == null || view.signIds.length == 0) {
			return;
		}
		final String[] signIds = view.signIds;

		// 1) 整牌底色：第一个带底色的标志决定（旧渲染的 firstBackground 语义）
		int firstBackground = 0;
		for (final String signId : signIds) {
			final SignResource sign = CustomResourceLoader.getSignById(signId);
			if (sign != null && sign.getBackgroundColor() != 0) {
				firstBackground = sign.getBackgroundColor();
				break;
			}
		}
		final int plateColor = (firstBackground != 0 ? firstBackground : 0xFFFFFF) | 0xFF000000;
		sink.drawTexture(WHITE_TEXTURE, 0.0F, 0.0F, Math.max(1.0F, view.width()), view.cellSize, plateColor);

		// 2) JS 整牌样式：格子内容由脚本渲染，这里不逐格画
		if (view.jsStyleScriptId != null) {
			return;
		}

		// 3) 逐格：底色 + 标志贴图（small 缩到 0.75 格并居中，flipTexture 水平镜像）
		for (int i = 0; i < signIds.length; i++) {
			final float cellX = view.cellStep * i;
			final int cellBackground = view.cellBackgroundColor(i) != 0
					? view.cellBackgroundColor(i) : plateColor;
			final SignResource sign = CustomResourceLoader.getSignById(signIds[i]);
			if (sign == null) {
				// 空格子：只铺底色
				sink.drawTexture(WHITE_TEXTURE, cellX, 0.0F, view.cellStep, view.cellSize, cellBackground);
				continue;
			}
			drawIconIntoCanvas(sink, sign, cellX, view.cellStep, 0.0F, view.cellSize, cellBackground);
		}
	}

	/**
	 * 兼容入口（1.20.1 的世界渲染调用点）：4.1 下世界渲染由
	 * {@link com.Nanbin.client.Render.RenderCRTRailwaySign} 负责，本入口只在存在画布上下文时生效，
	 * 因此等价于 {@link #drawIntoCanvas(CRTLegacySignView)}。
	 */
	public static void draw(CRTLegacySignView view, @Nullable GraphicsHolder graphicsHolder,
			@Nullable StoredMatrixTransformations storedMatrixTransformations, boolean drawBackground) {
		drawIntoCanvas(view);
	}

	/**
	 * 画「纯图标格」：底色 + 贴图（{@code small} 0.75 格居中，{@code flipTexture} 镜像）。
	 *
	 * @param cellX     格子左缘
	 * @param cellWidth 格子宽度
	 * @param size      内容高度
	 */
	public static void drawIconIntoCanvas(JSDrawSink sink, SignResource sign, float cellX, float cellWidth,
			float y, float size, int backgroundColor) {
		if (sink == null || sign == null) {
			return;
		}
		sink.drawTexture(WHITE_TEXTURE, cellX, y, cellWidth, size, backgroundColor | 0xFF000000);
		final float signSize = (sign.getSmall() ? 0.75F : 1.0F) * size;
		final float x = cellX + (cellWidth - signSize) / 2.0F;
		final float yOffset = y + (size - signSize) / 2.0F;
		if (sign.getFlipTexture()) {
			sink.drawTextureFlipped(sign.textureId, x, yOffset, signSize, signSize, -1);
		} else {
			sink.drawTexture(sign.textureId, x, yOffset, signSize, signSize, -1);
		}
	}

	/** 预览用朝向（旧档预览恒为平面正对）。 */
	public static Direction previewFacing() {
		return Direction.UP;
	}
}
