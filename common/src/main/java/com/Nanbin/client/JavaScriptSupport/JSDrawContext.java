package com.Nanbin.client.JavaScriptSupport;

import com.Nanbin.client.Render.SignDrawing;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import org.mtr.render.StoredMatrixTransformations;

import org.jetbrains.annotations.Nullable;

/**
 * JS 指示牌每帧绘制的上下文（ctx）。
 * <p>
 * 坐标与世界坐标一致：x 在 [0, getWidth()]，y 在 [0, getHeight()]；
 * getWidth()/getHeight() 返回指示牌实际渲染的宽高（世界单位），
 * 如 RailwaySign 高 0.5、宽 格数 × 0.5；格数与单格尺寸可用 getCellCount()/getCellSize() 获取。
 * <p>
 * 4.1 适配：4.0 直接调 {@code RenderCRTRailwaySign.renderJS*}（那套方法建立在 GraphicsHolder 上），
 * 现在统一走 {@link SignDrawing}；{@code facing} 只用于矩阵朝向，绘制本身不再需要它做镜像。
 */
public final class JSDrawContext {

	private final StoredMatrixTransformations storedMatrixTransformations;
	private final Direction facing;
	private final float startX;
	private final float startY;
	private final float cellSize;
	private final int cellCount;
	private final int backgroundColor;

	public JSDrawContext(StoredMatrixTransformations storedMatrixTransformations, Direction facing, float startX, float startY, float cellSize, int cellCount, boolean transparentBlack, int backgroundColor) {
		this.storedMatrixTransformations = storedMatrixTransformations;
		this.facing = facing;
		this.startX = startX;
		this.startY = startY;
		this.cellSize = cellSize;
		this.cellCount = cellCount;
		this.backgroundColor = backgroundColor;
	}

	/** 格数（整块指示牌的格子数量）。 */
	public int getCellCount() {
		return cellCount;
	}

	/** 指示牌渲染宽度（世界单位）: 格数 × 单格尺寸。 */
	public float getWidth() {
		return cellCount * cellSize;
	}

	/** 指示牌渲染高度（世界单位）: 单格尺寸（与 render 中原版渲染高度一致）。 */
	public float getHeight() {
		return cellSize;
	}

	/** 单格的世界尺寸。 */
	public float getCellSize() {
		return cellSize;
	}

	/**
	 * 当前是否处于「离屏烘焙画布」会话（{@code JSSignTextureBaker} 设置）。
	 *
	 * <p>JS 整牌样式有两条路径：世界渲染（有真实矩阵，走延后队列）与离屏烘焙
	 * （编辑器预览、世界渲染的 JS 贴图；<b>没有</b>世界矩阵，只能画进画布）。
	 * 以前两者共用延后队列，烘焙时带着 null 矩阵排队，回调执行时必崩。</p>
	 */
	@Nullable
	private static JSDrawSink canvas() {
		return JSDrawSink.current();
	}

	/** 既没有画布也没有世界矩阵时只警告一次（内容被丢弃，但绝不崩溃）。 */
	private static final java.util.Set<String> REPORTED_DROPPED = java.util.Collections.synchronizedSet(new java.util.HashSet<>());

	private static void reportDropped(String primitive) {
		if (REPORTED_DROPPED.add(primitive)) {
			com.Nanbin.Init.LOGGER.warn("JSDrawContext.{} dropped a draw: no bake canvas (JSDrawSink) and no StoredMatrixTransformations. "
					+ "JS sign content will be missing until a draw target is supplied.", primitive);
		}
	}

	public void drawText(String text, double x, double y, double w, double h, double color, double scale, boolean bold, boolean centered) {
		final JSDrawSink canvas = canvas();
		if (canvas != null) {
			SignDrawing.drawTextInBox(text, SignDrawing.canvas(canvas), startX + (float) x, startY + (float) y,
					(float) w, (float) h, normalizeColor(toArgb(color)), (float) scale, bold, centered);
			return;
		}
		if (storedMatrixTransformations == null) {
			reportDropped("drawText");
			return;
		}
		SignDrawing.drawTextInBox(text, storedMatrixTransformations, startX + (float) x, startY + (float) y, (float) w, (float) h, normalizeColor(toArgb(color)), (float) scale, bold, centered);
	}

	public void drawTexture(String identifier, double x, double y, double w, double h, double color) {
		final JSDrawSink canvas = canvas();
		if (canvas != null) {
			canvas.drawTexture(Identifier.of(identifier), startX + (float) x, startY + (float) y, (float) w, (float) h, toArgb(color));
			return;
		}
		if (storedMatrixTransformations == null) {
			reportDropped("drawTexture");
			return;
		}
		SignDrawing.scheduleTexture(storedMatrixTransformations, Identifier.of(identifier), true, org.mtr.render.QueuedRenderLayer.LIGHT_TRANSLUCENT,
				startX + (float) x, startY + (float) y, (float) w, (float) h, 0, 0, 1, 1, toArgb(color), SignDrawing.defaultLight());
	}

	public void drawRect(double x, double y, double w, double h, double color) {
		final JSDrawSink canvas = canvas();
		if (canvas != null) {
			canvas.fillRect(startX + (float) x, startY + (float) y, (float) w, (float) h, normalizeColor(toArgb(color)));
			return;
		}
		if (storedMatrixTransformations == null) {
			reportDropped("drawRect");
			return;
		}
		SignDrawing.scheduleRect(storedMatrixTransformations, startX + (float) x, startY + (float) y, (float) w, (float) h, normalizeColor(toArgb(color)), SignDrawing.defaultLight());
	}

	public void drawLine(double x1, double y1, double x2, double y2, double thickness, double color) {
		final float lx1 = startX + (float) x1;
		final float ly1 = startY + (float) y1;
		final float lx2 = startX + (float) x2;
		final float ly2 = startY + (float) y2;
		final JSDrawSink canvas = canvas();
		if (canvas != null) {
			// 画布侧没有「线段」图元：按有向矩形折成多边形（与延后路径的旋转矩形等价）
			final float dx = lx2 - lx1;
			final float dy = ly2 - ly1;
			final double length = Math.sqrt(dx * (double) dx + dy * (double) dy);
			if (length <= 1.0E-4D || thickness <= 0.0D) {
				return;
			}
			final float half = (float) thickness / 2.0F;
			final float nx = (float) (-dy / length) * half;
			final float ny = (float) (dx / length) * half;
			canvas.fillPolygon(
					new float[]{lx1 + nx, lx2 + nx, lx2 - nx, lx1 - nx},
					new float[]{ly1 + ny, ly2 + ny, ly2 - ny, ly1 - ny},
					normalizeColor(toArgb(color)));
			return;
		}
		if (storedMatrixTransformations == null) {
			reportDropped("drawLine");
			return;
		}
		SignDrawing.scheduleLine(storedMatrixTransformations, lx1, ly1, lx2, ly2, (float) thickness, normalizeColor(toArgb(color)));
	}

	/**
	 * 把脚本传入的颜色统一解释成 32 位 ARGB。
	 * <p>
	 * 脚本里的颜色来源有三种：Java {@code long}（{@code getSelectedColors()[i]}）、
	 * Java {@code int}（{@code getRouteColor(i)}）、以及 JS 自己算出的数字。
	 * Nashorn 会把前两者转成 double 传进来，若直接 {@code (int)} 强转，
	 * 任何 ARGB（≥ 0x80000000）都会按 Java 的浮点→整型饱和规则变成 0x7FFFFFFF（颜色发白）。
	 * 先转 {@code long} 再转 {@code int} 即可保留低 32 位。
	 */
	private static int toArgb(double color) {
		return (int) (long) color;
	}

	/** 旧接口兼容：把 execute 返回的结果（单个 {@link JSSignEngine.JSSignResult} 或数组）逐格绘制到本上下文。 */
	public void drawResults(Object result) {
		final JSSignEngine.JSSignResult[] results = JSSignEngine.toCellResults(result, cellCount);
		for (int i = 0; i < cellCount; i++) {
			final JSSignEngine.JSSignResult cell = results[Math.min(i, results.length - 1)];
			final String text = cell.getText();
			if (text == null || text.isEmpty()) {
				continue;
			}
			final int color = cell.getTextColor() != 0 ? cell.getTextColor() : 0xFF000000;
			final int bg = cell.getBackgroundColor() != 0 ? cell.getBackgroundColor() : backgroundColor;
			if (bg != 0) {
				drawRect(i * cellSize, 0, cellSize, cellSize, bg);
			}
			drawText(text, i * cellSize, 0, cellSize, cellSize, color, cell.getTextSize(), cell.isTextBold(), true);
		}
	}

	/** 若颜色没有 alpha（高位为 0），自动补为不透明。 */
	public static int normalizeColor(int color) {
		return (color & 0xFF000000) == 0 ? color | 0xFF000000 : color;
	}

	/** 本上下文对应的朝向（脚本用不到，供需要它的绘制扩展）。 */
	public Direction getFacing() {
		return facing;
	}
}
