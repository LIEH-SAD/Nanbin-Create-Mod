package com.Nanbin.client.Drawing;

import com.Nanbin.Registry.RegBlock.BlockCRTExitSign.Arrow;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.font.FontRenderContext;
import java.awt.font.GlyphVector;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.Nanbin.Init.LOGGER;

/**
 * CRT 出口指示牌纹理绘制（黄底黑字）。
 *
 * <p>画布比例严格等于模型三个纯黑面拼成的牌面：宽 14 px × 高 45 px（约 1:3.214），
 * 任何分辨率下比例恒定。版式参考重庆轨道交通出口牌：</p>
 * <pre>
 *   顶部大字：所选出口编号（多个出口取公共前缀，如 2A + 2B → 2）
 *   中部    ：方向箭头（左 / 右 / 上 / 下）
 *   下部    ：每选择一个出口为一段：
 *             标题行「编号 出口」+ 英文行「Exit 编号」
 *             目的地组（每条目的地按「中文|English」或单行文本，自动换行、左对齐）
 *             多个出口之间用细横线分隔
 * </pre>
 *
 * <p>目的地文本来自 MTR 车站出口数据（自由文本）：含 CJK 的行用思源黑体，
 * 其余用 Source Sans 3；用 {@code |} 分隔时前半段为中文、后半段为英文。
 * 内容过高时整体等比缩小，保证始终落在牌面内。</p>
 */
public final class ExitSignRenderer {

	private ExitSignRenderer() {
	}

	/** 牌面宽高比：模型正面黑面宽 14 px（x 1..15）、总高 45 px（14 + 16 + 15）。 */
	public static final float PANEL_ASPECT = 14F / 45F;
	public static final int COLOR_BACKGROUND = 0xFFFFF200;
	public static final int COLOR_INK = 0xFF221F1F;
	private static final int COLOR_HINT = 0xFF8A8A8A;

	/** 牌面左 / 右文字边距（相对牌宽）。 */
	private static final float SIDE_MARGIN_RATIO = 0.11F;
	private static final float DEST_MAX_WIDTH_RATIO = 1F - SIDE_MARGIN_RATIO * 2F;

	// ---- 版式（相对牌高 H）----
	private static final float TOP_MARGIN_RATIO = 0.050F;
	private static final float BIG_CODE_CENTER_RATIO = 0.150F;
	private static final float BIG_CODE_CAP_RATIO = 0.170F;
	private static final float BIG_CODE_MAX_WIDTH_RATIO = 0.88F;
	private static final float ARROW_CENTER_RATIO = 0.360F;
	private static final float ARROW_HEIGHT_RATIO = 0.115F;
	private static final float ARROW_MAX_WIDTH_RATIO = 0.55F;
	private static final float SECTIONS_TOP_RATIO = 0.455F;
	private static final float SECTIONS_MAX_BOTTOM_RATIO = 0.935F;

	// ---- 字号（相对牌高 H）----
	private static final float HEADER_CODE_SIZE_RATIO = 0.095F;
	private static final float HEADER_LABEL_SIZE_RATIO = 0.058F;
	private static final float HEADER_EN_SIZE_RATIO = 0.030F;
	private static final float DEST_ZH_SIZE_RATIO = 0.047F;
	private static final float DEST_EN_SIZE_RATIO = 0.031F;

	/** 一个出口段：出口编号（如 "1"、"2A"）+ 目的地原文列表。 */
	public record Section(String code, List<String> destinations) {

		public Section {
			code = code == null ? "" : code.trim();
			destinations = destinations == null ? Collections.emptyList() : List.copyOf(destinations);
		}
	}

	private record Fonts(Font zhRegular, Font zhBold, Font sansRegular, Font sansBold) {
	}

	/**
	 * 绘制一张出口牌贴图。
	 *
	 * @param height      画布高度（像素），宽度按 {@link #PANEL_ASPECT} 推导
	 * @param arrow       箭头方向
	 * @param sections    所选出口段（顺序即显示顺序）；为空时绘制未配置占位提示
	 * @param zhRegular   中文常规字体（标题「出口」）
	 * @param zhBold      中文粗体（中文目的地）
	 * @param sansRegular 英文字体（Exit 行、英文目的地）
	 * @param sansBold    英文粗体（大编号、出口编号）
	 */
	public static BufferedImage render(int height, Arrow arrow, List<Section> sections,
			Font zhRegular, Font zhBold, Font sansRegular, Font sansBold) {
		try {
			final int h = Math.max(45, height);
			final int w = Math.max(14, Math.round(h * PANEL_ASPECT));
			final BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
			final Graphics2D g = image.createGraphics();
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
			g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

			g.setColor(new Color(COLOR_BACKGROUND, true));
			g.fillRect(0, 0, w, h);
			g.setColor(new Color(COLOR_INK, true));

			final Arrow resolvedArrow = arrow == null ? Arrow.LEFT : arrow;
			final List<Section> resolvedSections = sections == null ? Collections.emptyList() : sections;
			final Fonts fonts = new Fonts(zhRegular, zhBold, sansRegular, sansBold);
			final float cx = w / 2F;

			if (resolvedSections.isEmpty()) {
				drawArrow(g, resolvedArrow, cx, ARROW_CENTER_RATIO * h, ARROW_MAX_WIDTH_RATIO * w, ARROW_HEIGHT_RATIO * h);
				drawPlaceholder(g, cx, w, h, fonts);
				g.dispose();
				return image;
			}

			final String bigCode = bigCode(resolvedSections);
			if (!bigCode.isEmpty()) {
				drawBigCode(g, bigCode, cx, BIG_CODE_CENTER_RATIO * h, BIG_CODE_CAP_RATIO * h,
						BIG_CODE_MAX_WIDTH_RATIO * w, fonts.sansBold());
			}
			drawArrow(g, resolvedArrow, cx, ARROW_CENTER_RATIO * h, ARROW_MAX_WIDTH_RATIO * w, ARROW_HEIGHT_RATIO * h);

			// 先按基础字号完成换行与高度计算，再按可用高度整体缩放
			final List<Block> blocks = buildBlocks(g, resolvedSections, w, h, fonts);
			float totalHeight = 0F;
			for (final Block block : blocks) {
				totalHeight += block.height();
			}
			final float available = SECTIONS_MAX_BOTTOM_RATIO * h - SECTIONS_TOP_RATIO * h;
			final float scale = totalHeight > available && totalHeight > 0F ? available / totalHeight : 1F;
			float y = SECTIONS_TOP_RATIO * h;
			for (final Block block : blocks) {
				final float blockHeight = block.height() * scale;
				block.draw(g, y, scale, w, h, fonts);
				y += blockHeight;
			}
			g.dispose();
			return image;
		} catch (Exception e) {
			LOGGER.error("Failed to render exit sign texture", e);
			return null;
		}
	}

	/** 顶部大编号：单出口用其编号；多出口取公共前缀（如 2A + 2B → 2），无公共前缀则留空。 */
	private static String bigCode(List<Section> sections) {
		if (sections.size() == 1) {
			return sections.get(0).code();
		}
		String prefix = sections.get(0).code();
		for (final Section section : sections) {
			final String code = section.code();
			int common = 0;
			while (common < prefix.length() && common < code.length() && prefix.charAt(common) == code.charAt(common)) {
				common++;
			}
			prefix = prefix.substring(0, common);
			if (prefix.isEmpty()) {
				return "";
			}
		}
		return prefix;
	}

	private static List<Block> buildBlocks(Graphics2D g, List<Section> sections, float w, float h, Fonts fonts) {
		final List<Block> blocks = new ArrayList<>();
		for (int i = 0; i < sections.size(); i++) {
			final Section section = sections.get(i);
			if (i > 0) {
				blocks.add(new DividerBlock(h * 0.050F));
			}
			blocks.add(new HeaderBlock(section.code(),
					HEADER_CODE_SIZE_RATIO * h, HEADER_LABEL_SIZE_RATIO * h, HEADER_EN_SIZE_RATIO * h));
			blocks.add(new GapBlock(h * 0.014F));
			final List<String> destinations = section.destinations();
			for (final String destination : destinations) {
				if (destination == null || destination.trim().isEmpty()) {
					continue;
				}
				final DestBlock destBlock = buildDestBlock(g, destination.trim(), w, h, fonts);
				if (destBlock.lines().isEmpty()) {
					continue;
				}
				blocks.add(destBlock);
				blocks.add(new GapBlock(h * 0.018F));
			}
		}
		if (!blocks.isEmpty()) {
			// 去掉末尾多余间距
			final Block last = blocks.get(blocks.size() - 1);
			if (last instanceof GapBlock) {
				blocks.remove(blocks.size() - 1);
			}
		}
		return blocks;
	}

	/** 把一条 MTR 出口目的地原文拆成「中文|英文」若干行并自动换行。 */
	private static DestBlock buildDestBlock(Graphics2D g, String raw, float w, float h, Fonts fonts) {
		final String visible = raw.split("\\|\\|", -1)[0];
		final String[] parts = visible.split("\\|", -1);
		final List<Line> lines = new ArrayList<>();
		final float maxWidth = w * DEST_MAX_WIDTH_RATIO;
		for (final String part : parts) {
			final String text = part.trim();
			if (text.isEmpty()) {
				continue;
			}
			final boolean cjk = FontRenderUtils.containsCjk(text);
			final float size = (cjk ? DEST_ZH_SIZE_RATIO : DEST_EN_SIZE_RATIO) * h;
			final Font baseFont = cjk ? fonts.zhBold() : fonts.sansRegular();
			final Font font = baseFont.deriveFont(size);
			for (final String wrapped : wrapText(g, text, font, maxWidth)) {
				lines.add(new Line(wrapped, cjk, size));
			}
		}
		return new DestBlock(lines);
	}

	/** 按像素宽度换行：CJK 或没有空格的串按字符断行，拉丁文本优先按单词断行。 */
	private static List<String> wrapText(Graphics2D g, String text, Font font, float maxWidth) {
		final List<String> lines = new ArrayList<>();
		if (text.isEmpty()) {
			return lines;
		}
		if (textWidth(g, font, text) <= maxWidth) {
			lines.add(text);
			return lines;
		}
		if (FontRenderUtils.containsCjk(text) || !text.contains(" ")) {
			final StringBuilder current = new StringBuilder();
			for (int i = 0; i < text.length(); i++) {
				final char c = text.charAt(i);
				if (current.length() > 0 && textWidth(g, font, current.toString() + c) > maxWidth) {
					lines.add(current.toString().trim());
					current.setLength(0);
				}
				current.append(c);
			}
			if (current.length() > 0) {
				lines.add(current.toString().trim());
			}
			return lines;
		}
		final String[] words = text.split(" ");
		StringBuilder current = new StringBuilder();
		for (final String word : words) {
			if (word.isEmpty()) {
				continue;
			}
			final String candidate = current.length() == 0 ? word : current + " " + word;
			if (textWidth(g, font, candidate) <= maxWidth) {
				current.setLength(0);
				current.append(candidate);
				continue;
			}
			if (current.length() > 0) {
				lines.add(current.toString());
				current.setLength(0);
			}
			if (textWidth(g, font, word) <= maxWidth) {
				current.append(word);
			} else {
				// 单个单词就超宽：按字符拆开
				final StringBuilder piece = new StringBuilder();
				for (int i = 0; i < word.length(); i++) {
					final char c = word.charAt(i);
					if (piece.length() > 0 && textWidth(g, font, piece.toString() + c) > maxWidth) {
						lines.add(piece.toString());
						piece.setLength(0);
					}
					piece.append(c);
				}
				current.append(piece);
			}
		}
		if (current.length() > 0) {
			lines.add(current.toString());
		}
		return lines;
	}

	private static void drawBigCode(Graphics2D g, String code, float cx, float centerY, float targetCap, float maxWidth, Font boldFont) {
		// Source Sans 3 大写字母高约 0.66 em
		float size = targetCap / 0.66F;
		Font font = boldFont.deriveFont(size);
		final float width = textWidth(g, font, code);
		if (width > maxWidth && width > 0F) {
			final float ratio = maxWidth / width;
			if (ratio >= 0.55F) {
				// 轻微压窄（模拟窄体字），保持与其它牌一致的字高
				font = font.deriveFont(AffineTransform.getScaleInstance(ratio, 1F));
			} else {
				size *= ratio;
				font = boldFont.deriveFont(size);
			}
		}
		final Rectangle2D bounds = visualBounds(g, font, code);
		if (bounds == null) {
			return;
		}
		g.setFont(font);
		final float x = cx - (float) (bounds.getX() + bounds.getWidth() / 2F);
		final float baseline = centerY - (float) (bounds.getY() + bounds.getHeight() / 2F);
		g.drawString(code, x, baseline);
	}

	private static void drawArrow(Graphics2D g, Arrow arrow, float cx, float cy, float maxWidth, float height) {
		final float w = Math.min(maxWidth, height * 1.5F);
		final float headLength = height * 0.5F;
		final float shaftHalf = height * 0.16F;
		final float x0 = -w / 2F;
		final float x1 = w / 2F;
		final Path2D.Float path = new Path2D.Float();
		path.moveTo(x0, 0F);
		path.lineTo(x0 + headLength, -height / 2F);
		path.lineTo(x0 + headLength, -shaftHalf);
		path.lineTo(x1, -shaftHalf);
		path.lineTo(x1, shaftHalf);
		path.lineTo(x0 + headLength, shaftHalf);
		path.lineTo(x0 + headLength, height / 2F);
		path.closePath();

		final double degrees = switch (arrow) {
			case LEFT -> 0D;
			case UP -> 90D;
			case RIGHT -> 180D;
			case DOWN -> 270D;
		};
		final AffineTransform transform = new AffineTransform();
		transform.translate(cx, cy);
		transform.rotate(Math.toRadians(degrees));
		g.setColor(new Color(COLOR_INK, true));
		g.fill(transform.createTransformedShape(path));
	}

	private static void drawPlaceholder(Graphics2D g, float cx, float w, float h, Fonts fonts) {
		// 尚未选择出口：居中显示「出口 / Exit」与灰色提示
		final float zhSize = h * 0.095F;
		final Font zhFont = fonts.zhRegular().deriveFont(zhSize);
		final String zh = "出口";
		drawCentered(g, zhFont, zh, cx, h * 0.520F);

		final float enSize = h * 0.050F;
		final Font enFont = fonts.sansBold().deriveFont(enSize);
		drawCentered(g, enFont, "EXIT", cx, h * 0.600F);

		final float hintSize = h * 0.027F;
		final Font hintZh = fonts.zhRegular().deriveFont(hintSize);
		final Font hintEn = fonts.sansRegular().deriveFont(hintSize);
		g.setColor(new Color(COLOR_HINT, true));
		drawFittedLine(g, hintZh, "未选择出口", cx, h * 0.675F, w * 0.84F);
		drawFittedLine(g, hintEn, "No exit selected", cx, h * 0.708F, w * 0.84F);
	}

	private static void drawFittedLine(Graphics2D g, Font font, String text, float cx, float centerY, float maxWidth) {
		Font fitted = font;
		final float width = textWidth(g, fitted, text);
		if (width > maxWidth && width > 0F) {
			fitted = font.deriveFont(font.getSize2D() * (maxWidth / width));
		}
		drawCentered(g, fitted, text, cx, centerY);
	}

	private static void drawCentered(Graphics2D g, Font font, String text, float cx, float centerY) {
		final Rectangle2D bounds = visualBounds(g, font, text);
		if (bounds == null) {
			return;
		}
		g.setFont(font);
		final float x = cx - (float) (bounds.getX() + bounds.getWidth() / 2F);
		final float baseline = centerY - (float) (bounds.getY() + bounds.getHeight() / 2F);
		g.drawString(text, x, baseline);
	}

	private static Rectangle2D visualBounds(Graphics2D g, Font font, String text) {
		if (text == null || text.isEmpty()) {
			return null;
		}
		final FontRenderContext frc = g.getFontRenderContext();
		final GlyphVector glyphVector = font.createGlyphVector(frc, text);
		final Rectangle2D bounds = glyphVector.getVisualBounds();
		return bounds.getWidth() <= 0D || bounds.getHeight() <= 0D ? null : bounds;
	}

	private static float textWidth(Graphics2D g, Font font, String text) {
		if (text == null || text.isEmpty()) {
			return 0F;
		}
		final FontRenderContext frc = g.getFontRenderContext();
		final GlyphVector glyphVector = font.createGlyphVector(frc, text);
		return (float) glyphVector.getLogicalBounds().getWidth();
	}

	// ─── 区块 ────────────────────────────────────────────────────────

	private interface Block {
		float height();

		void draw(Graphics2D g, float top, float scale, float w, float h, Fonts fonts);
	}

	private record GapBlock(float height) implements Block {
		@Override
		public void draw(Graphics2D g, float top, float scale, float w, float h, Fonts fonts) {
		}
	}

	private record DividerBlock(float height) implements Block {
		@Override
		public void draw(Graphics2D g, float top, float scale, float w, float h, Fonts fonts) {
			final float thickness = Math.max(1F, h * 0.0035F * scale);
			final float y = top + height * scale / 2F - thickness / 2F;
			g.setColor(new Color(COLOR_INK, true));
			g.fill(new Rectangle2D.Float(w * 0.07F, y, w * 0.86F, thickness));
		}
	}

	/** 出口标题：中文行「编号 出口」（编号粗大、出口较小，基线对齐）+ 英文行「Exit 编号」。 */
	private record HeaderBlock(String code, float codeSize, float labelSize, float enSize) implements Block {

		@Override
		public float height() {
			return codeSize * 1.05F + enSize * 1.45F;
		}

		@Override
		public void draw(Graphics2D g, float top, float scale, float w, float h, Fonts fonts) {
			final float sCode = codeSize * scale;
			final float sLabel = labelSize * scale;
			final float sEn = enSize * scale;
			final Font codeFont = fonts.sansBold().deriveFont(sCode);
			final Font labelFont = fonts.zhRegular().deriveFont(sLabel);
			final Font enFont = fonts.sansRegular().deriveFont(sEn);
			final String label = "出口";
			final String en = "Exit " + code;
			final float gap = sLabel * 0.34F;

			final Rectangle2D codeBounds = visualBounds(g, codeFont, code);
			final Rectangle2D labelBounds = visualBounds(g, labelFont, label);
			final float codeWidth = codeBounds == null ? 0F : (float) codeBounds.getWidth();
			final float labelWidth = labelBounds == null ? 0F : (float) labelBounds.getWidth();
			final float rowWidth = codeWidth + (codeWidth > 0F && labelWidth > 0F ? gap : 0F) + labelWidth;
			final float rowHeight = codeSize * 1.05F * scale;
			final float rowCenterY = top + rowHeight / 2F;
			float x = (w - rowWidth) / 2F;

			g.setColor(new Color(COLOR_INK, true));
			float codeBottom = rowCenterY;
			if (codeBounds != null) {
				g.setFont(codeFont);
				final float baseline = rowCenterY - (float) (codeBounds.getY() + codeBounds.getHeight() / 2F);
				g.drawString(code, x - (float) codeBounds.getX(), baseline);
				codeBottom = baseline + (float) (codeBounds.getY() + codeBounds.getHeight());
				x += codeWidth + (labelWidth > 0F ? gap : 0F);
			}
			if (labelBounds != null) {
				g.setFont(labelFont);
				final float baseline = codeBottom - (float) (labelBounds.getY() + labelBounds.getHeight());
				g.drawString(label, x - (float) labelBounds.getX(), baseline);
			}

			final float enRowTop = top + rowHeight + sEn * 0.10F;
			final float enRowHeight = enSize * 1.30F * scale;
			drawCentered(g, enFont, en, w / 2F, enRowTop + enRowHeight / 2F);
		}
	}

	/** 一条出口目的地：可能包含中文行 + 英文行（按 {@code |} 分隔或自动判断字体）。 */
	private record DestBlock(List<Line> lines) implements Block {

		@Override
		public float height() {
			float total = 0F;
			for (final Line line : lines) {
				total += line.size() * 1.28F;
			}
			return total;
		}

		@Override
		public void draw(Graphics2D g, float top, float scale, float w, float h, Fonts fonts) {
			final float left = w * SIDE_MARGIN_RATIO;
			float y = top;
			for (final Line line : lines) {
				final float size = line.size();
				final float lineHeight = size * 1.28F * scale;
				final Font font = (line.cjk() ? fonts.zhBold() : fonts.sansRegular()).deriveFont(size * scale);
				final Rectangle2D bounds = visualBounds(g, font, line.text());
				if (bounds != null) {
					g.setColor(new Color(COLOR_INK, true));
					g.setFont(font);
					final float x = left - (float) bounds.getX();
					final float baseline = y + lineHeight / 2F - (float) (bounds.getY() + bounds.getHeight() / 2F);
					g.drawString(line.text(), x, baseline);
				}
				y += lineHeight;
			}
		}
	}

	private record Line(String text, boolean cjk, float size) {
	}
}
