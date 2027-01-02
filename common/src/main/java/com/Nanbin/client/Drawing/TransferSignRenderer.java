package com.Nanbin.client.Drawing;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.font.FontRenderContext;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;

import static com.Nanbin.Init.LOGGER;

/**
 * CRT 换乘指示牌纹理绘制（贴地贴纸版）。
 *
 * <p>构图严格按官方图例转正后的横版箭头（1500×700 mm ≈ 2.14:1，原图实测 2.07:1）：
 * 左向箭头 + 右端线路编号圆徽，箭杆内两行白字（英文在上、中文「换乘 N号线」在下）。
 * 箭头、圆徽、文字全部按圆徽半径 R 的比例绘制，任何分辨率下比例恒定：</p>
 *
 * <pre>
 * 以箭头尖为原点，+x 向右、+y 向下（单位 R）：
 *   箭头尖 (0,0) → 上翼外角 (0.95,-0.95) → 上翼右角 (2.10,-0.95)
 *   → 上缺口内角 (1.68,-0.53) → 箭杆上缘 (3.14,-0.53)
 *   → 圆徽心 (3.14,0)，半径 1.00；下缘关于 y=0 对称。
 *   白色内环半径 0.85R、线宽 0.085R。
 * </pre>
 *
 * <p>圆徽编号与中文行的每个字（含数字）统一逆时针旋转 90°（字头指向箭头方向），
 * 中文行逐字沿同一条水平中心线排布，数字与汉字视觉高度一致、完全对齐。
 * 数字一律使用 SOURCE_SANS_REGULAR，不做特殊字形。必须在渲染线程调用。</p>
 */
public final class TransferSignRenderer {

	private TransferSignRenderer() {
	}

	/** 贴纸宽高比（原型 1500×700 mm，现放大 1.5 倍至 2250×1050 mm）。纹理画布与渲染四边形同比例，杜绝拉伸。 */
	public static final float STICKER_ASPECT = 1500F / 700F;

	// ---- 箭头与圆徽（相对圆徽半径 R）----
	/** 设计总宽 = 4.138R，总高 = 2R；画布内留边，圆徽半径按高度取。 */
	private static final float RADIUS_HEIGHT_RATIO = 0.47F;
	private static final float CIRCLE_CENTER_X = 3.138F;
	private static final float WING_OUTER_X = 0.95F;
	private static final float WING_Y = 0.95F;
	private static final float WING_RIGHT_X = 2.10F;
	private static final float NOTCH_INNER_X = 1.68F;
	private static final float SHAFT_Y = 0.53F;
	private static final float RING_RADIUS_RATIO = 0.85F;
	private static final float RING_WIDTH_RATIO = 0.085F;

	// ---- 文字（相对 R）----
	private static final float TEXT_CENTER_X = 1.37F;
	private static final float TEXT_MAX_WIDTH = 1.78F;
	private static final float EN_CENTER_Y = -0.135F;
	private static final float EN_FONT_RATIO = 0.215F;
	private static final float ZH_CENTER_Y = 0.09F;
	private static final float ZH_FONT_RATIO = 0.27F;
	/** 数字反转 90° 后视觉高度取字宽，需比汉字字号大才能与汉字同高。 */
	private static final float ZH_NUMBER_FONT_RATIO = 0.68F;
	/** 汉字之间与数字两侧按图例留白（相对 R）。 */
	private static final float ZH_TIGHT_GAP_RATIO = 0.045F;
	private static final float ZH_NUMBER_GAP_RATIO = 0.075F;
	private static final float CIRCLE_FONT_RATIO = 1.56F;
	/** 未旋转坐标系的字体渲染上下文，用于取字形紧致墨迹外接框。 */
	private static final FontRenderContext IDENTITY_FRC = new FontRenderContext(new AffineTransform(), true, true);

	/**
	 * 绘制一张换乘指示牌贴图。
	 *
	 * @param height     画布高度（像素），宽度按 {@link #STICKER_ASPECT} 推导
	 * @param lineColor  线路色（只取 RGB）
	 * @param number     圆内编号（如 "3"、"环"）
	 * @param zhLabel    中文行（如 "换乘3号线"），可为空
	 * @param enLabel    英文行（如 "Transfer to Line 3"），可为空
	 * @param zhFont     中文字体
	 * @param enFont     英文字体
	 * @param numberFont 数字字体（SOURCE_SANS_REGULAR）
	 */
	public static BufferedImage render(int height, int lineColor, String number, String zhLabel, String enLabel,
			Font zhFont, Font enFont, Font numberFont) {
		try {
			final int h = Math.max(16, height);
			final int w = Math.max(16, Math.round(h * STICKER_ASPECT));
			final BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
			final Graphics2D g = image.createGraphics();
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
			g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

			final Color color = new Color(lineColor | 0xFF000000, true);
			final float r = RADIUS_HEIGHT_RATIO * h;
			final float tipX = (w - 4.138F * r) / 2F;
			final float cy = h / 2F;
			final float cx = tipX + CIRCLE_CENTER_X * r;

			drawArrow(g, tipX, cy, r, color);
			drawCircle(g, cx, cy, r, color, number, numberFont != null ? numberFont : enFont);
			drawTexts(g, tipX, cy, r, zhLabel, enLabel, zhFont, enFont, numberFont != null ? numberFont : enFont);
			g.dispose();
			return image;
		} catch (Exception e) {
			LOGGER.error("Failed to render transfer sign for number={}", number, e);
			return null;
		}
	}

	/** 45° 双缺口左向箭头；尾端伸入圆徽内部由圆徽覆盖。 */
	private static void drawArrow(Graphics2D g, float tipX, float cy, float r, Color color) {
		final float[] xs = {0F, WING_OUTER_X, WING_RIGHT_X, NOTCH_INNER_X, CIRCLE_CENTER_X};
		final Path2D.Float path = new Path2D.Float();
		path.moveTo(tipX, cy);
		path.lineTo(tipX + xs[1] * r, cy - WING_Y * r);
		path.lineTo(tipX + xs[2] * r, cy - WING_Y * r);
		path.lineTo(tipX + xs[3] * r, cy - SHAFT_Y * r);
		path.lineTo(tipX + xs[4] * r, cy - SHAFT_Y * r);
		path.lineTo(tipX + xs[4] * r, cy + SHAFT_Y * r);
		path.lineTo(tipX + xs[3] * r, cy + SHAFT_Y * r);
		path.lineTo(tipX + xs[2] * r, cy + WING_Y * r);
		path.lineTo(tipX + xs[1] * r, cy + WING_Y * r);
		path.closePath();
		g.setColor(color);
		g.fill(path);
	}

	/** 线路色实心圆 + 白色内环 + 逆时针旋转 90° 的白色编号。 */
	private static void drawCircle(Graphics2D g, float cx, float cy, float r, Color color, String number, Font numberFont) {
		g.setColor(color);
		g.fill(new Ellipse2D.Float(cx - r, cy - r, r * 2F, r * 2F));

		final float ringRadius = r * RING_RADIUS_RATIO;
		final float ringWidth = Math.max(1F, r * RING_WIDTH_RATIO);
		g.setColor(Color.WHITE);
		g.setStroke(new BasicStroke(ringWidth, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
		final float ringDrawR = ringRadius - ringWidth / 2F;
		g.draw(new Ellipse2D.Float(cx - ringDrawR, cy - ringDrawR, ringDrawR * 2F, ringDrawR * 2F));

		if (number == null || number.isEmpty() || numberFont == null) {
			return;
		}
		Font font = numberFont.deriveFont(Font.PLAIN, Math.max(1F, r * CIRCLE_FONT_RATIO));
		// 旋转 90° 后，字宽变为视觉高度、字高变为视觉长度；约束在白环内
		final float maxLen = ringRadius * 1.70F;
		final float maxThick = ringRadius * 2.00F;
		final float len = stringWidth(number, font, g);
		final float thick = font.getSize2D() * 0.78F;
		final float scale = Math.min(1F, Math.min(maxLen / Math.max(1F, len), maxThick / Math.max(1F, thick)));
		if (scale < 1F) {
			font = font.deriveFont(font.getSize2D() * scale);
		}
		final Graphics2D tg = (Graphics2D) g.create();
		tg.setColor(Color.WHITE);
		tg.translate(cx, cy);
		tg.rotate(-Math.PI / 2F); // 数字顶端指向箭头方向（左）
		tg.setFont(font);
		// 必须在未旋转的 FontRenderContext 下取紧致墨迹框；旋转后的 getStringBounds 会得到斜向包围盒，数字会偏心
		final Rectangle2D bounds = visualBounds(font, number);
		tg.drawString(number, -(float) (bounds.getX() + bounds.getWidth() / 2F),
				-(float) (bounds.getY() + bounds.getHeight() / 2F));
		tg.dispose();
	}

	/** 箭杆内两行白字：英文在上；中文行每个字（含数字）统一逆时针旋转 90° 并共中心线对齐。 */
	private static void drawTexts(Graphics2D g, float tipX, float cy, float r,
			String zhLabel, String enLabel, Font zhFont, Font enFont, Font numberFont) {
		final boolean hasZh = zhLabel != null && !zhLabel.isEmpty() && zhFont != null;
		final boolean hasEn = enLabel != null && !enLabel.isEmpty() && enFont != null;
		if (!hasZh && !hasEn) {
			return;
		}
		Font en = hasEn ? enFont.deriveFont(Font.PLAIN, Math.max(1F, r * EN_FONT_RATIO)) : null;
		Font zh = hasZh ? zhFont.deriveFont(Font.PLAIN, Math.max(1F, r * ZH_FONT_RATIO)) : null;
		Font num = hasZh ? (numberFont != null ? numberFont : enFont).deriveFont(Font.PLAIN, Math.max(1F, r * ZH_NUMBER_FONT_RATIO)) : null;

		final float centerX = tipX + TEXT_CENTER_X * r;
		g.setColor(Color.WHITE);
		if (en != null) {
			final float enWidth = stringWidth(enLabel, en, g);
			final float maxWidth = r * TEXT_MAX_WIDTH;
			if (enWidth > maxWidth) {
				en = en.deriveFont(en.getSize2D() * maxWidth / enWidth);
			}
			g.setFont(en);
			final Rectangle2D bounds = g.getFontMetrics().getStringBounds(enLabel, g);
			final float targetY = cy + EN_CENTER_Y * r;
			g.drawString(enLabel, centerX - (float) (bounds.getX() + bounds.getWidth() / 2F),
					targetY - (float) (bounds.getY() + bounds.getHeight() / 2F));
		}
		if (zh != null) {
			drawRotatedZhLine(g, centerX, cy + ZH_CENTER_Y * r, r, zhLabel, zh, num);
		}
	}

	/**
	 * 将整行中文按官方图例方向逆时针旋转 90° 绘制：字头朝左（指向箭头），
	 * 阅读顺序自左向右，每个字（含数字）的墨迹中心落在同一条水平中心线上。
	 *
	 * <p>做法：在旋转 -90° 的坐标系（等价于官方竖版箭头）里逐字正向绘制，
	 * 沿局部 +y（对应画布 +x）依次排布，并对每个字的墨迹外接框做双向居中。</p>
	 */
	private static void drawRotatedZhLine(Graphics2D g, float centerX, float centerY, float r,
			String text, Font zh, Font num) {
		final float tightGap = r * ZH_TIGHT_GAP_RATIO;
		final float numGap = r * ZH_NUMBER_GAP_RATIO;
		final Graphics2D tg = (Graphics2D) g.create();
		tg.setColor(Color.WHITE);
		tg.translate(centerX, centerY);
		tg.rotate(-Math.PI / 2F);

		final float maxWidth = r * TEXT_MAX_WIDTH;
		float total = measureStack(text, zh, num, tightGap, numGap);
		final float scale = total > maxWidth ? maxWidth / total : 1F;
		if (scale < 1F) {
			zh = zh.deriveFont(zh.getSize2D() * scale);
			if (num != null) {
				num = num.deriveFont(num.getSize2D() * scale);
			}
			total = measureStack(text, zh, num, tightGap * scale, numGap * scale);
		}

		float cursor = -total / 2F;
		for (int i = 0; i < text.length(); i++) {
			final char c = text.charAt(i);
			final Font font = isNumberChar(c) && num != null ? num : zh;
			final Rectangle2D bounds = visualBounds(font, String.valueOf(c));
			// 局部 x 方向按紧致墨迹居中 → 画布上所有字共用 centerY 这条水平中心线
			final float x = -(float) (bounds.getX() + bounds.getWidth() / 2F);
			final float y = cursor - (float) bounds.getY();
			tg.setFont(font);
			tg.drawString(String.valueOf(c), x, y);
			cursor += (float) bounds.getHeight() + gapAfter(c, i, text, tightGap * scale, numGap * scale);
		}
		tg.dispose();
	}

	private static float measureStack(String text, Font zh, Font num, float tightGap, float numGap) {
		float total = 0F;
		for (int i = 0; i < text.length(); i++) {
			final char c = text.charAt(i);
			final Font font = isNumberChar(c) && num != null ? num : zh;
			total += (float) visualBounds(font, String.valueOf(c)).getHeight();
			total += gapAfter(c, i, text, tightGap, numGap);
		}
		return total;
	}

	/** 数字与相邻汉字之间的间距比汉字之间更宽，与参考图一致。 */
	private static float gapAfter(char c, int index, String text, float tightGap, float numGap) {
		if (index >= text.length() - 1) {
			return 0F;
		}
		return isNumberChar(c) || isNumberChar(text.charAt(index + 1)) ? numGap : tightGap;
	}

	private static Rectangle2D visualBounds(Font font, String text) {
		return font.createGlyphVector(IDENTITY_FRC, text).getVisualBounds();
	}

	private static boolean isNumberChar(char c) {
		return Character.isDigit(c);
	}

	private static float stringWidth(String text, Font font, Graphics2D g) {
		return font == null || text == null ? 0F : (float) g.getFontMetrics(font).getStringBounds(text, g).getWidth();
	}
}
