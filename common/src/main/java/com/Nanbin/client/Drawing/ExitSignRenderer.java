package com.Nanbin.client.Drawing;

import com.Nanbin.Registry.RegBlock.BlockCRTExitSign.Arrow;

import java.awt.BasicStroke;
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
 * <p>画布比例严格等于模型三个纯黑面拼成的牌面：宽 13.37 px × 高 47 px，
 * 设计坐标直接采用参考图黄面的像素尺寸 163 × 573，1:1 映射。</p>
 *
 * <pre>
 *   大编号（多个出口取公共前缀，如 2A + 2B → 2）           x 24 起，墨迹 y 60..147，高 87
 *   箭头（模组箭头贴图，按墨迹包围盒缩放进 60×65 框）       x 25..85，y 173..238
 *   出口标题：粗体编号 + 常规体「出口」+ 下方常规体「Exit」   y 265..291
 *   出口正文（每个出口一段）：
 *       中文目的地（Source Han Sans Bold，逐字换行） + 英文（Source Sans Regular，单行超宽压缩）
 * </pre>
 *
 * <p><b>翻转（flipped）</b>：flip 标识为 true 时整版水平镜像——箭头框贴到镜像位置且图形翻转
 * （左箭头变右箭头、左上变右上、折返弯折换边），大编号右对齐、标题变为「出口 编号」、正文右对齐。
 * 上下箭头图形左右对称，无翻转意义，flip 对其不生效。</p>
 *
 * <p>内容超过牌面可用高度时（多个出口 / 大量目的地）整版等比缩小。</p>
 */
public final class ExitSignRenderer {

	private ExitSignRenderer() {
	}

	/** 牌面宽高比：163 : 573（与参考图黄面一致）。 */
	public static final float PANEL_ASPECT = 163F / 573F;
	public static final int COLOR_BACKGROUND = 0xFFFFF200;
	public static final int COLOR_INK = 0xFF221F1F;
	private static final int COLOR_HINT = 0xFF7E7E7E;

	// ─── 设计坐标系（= 参考图像素坐标 163 × 573） ─────────────────────

	private static final float DESIGN_WIDTH = 163F;
	private static final float DESIGN_HEIGHT = 573F;
	private static final float CENTER_X = DESIGN_WIDTH / 2F;

	// 大编号：参考图墨迹 x 24..152（"2A" 宽 129）、y 60..146（高 87）
	private static final float BIG_CODE_LEFT = 24F;
	private static final float BIG_CODE_TOP = 60F;
	private static final float BIG_CODE_INK_HEIGHT = 87F;
	private static final float BIG_CODE_MAX_WIDTH = 129F;

	// 箭头：参考图墨迹 x 25..84（宽 60）、y 173..237（高 65）
	private static final float ARROW_LEFT = 25F;
	private static final float ARROW_TOP = 173F;
	private static final float ARROW_WIDTH = 60F;
	private static final float ARROW_HEIGHT = 65F;

	// 出口标题：参考图 y 265..290，编号墨迹高 26；「出口」高 15、跟在编号后；「Exit」高 8、贴标题底。
	// 参考图编号与「出口」墨迹间隙只有 1px，但参考字体（A 底部收窄）视觉留白充足；
	// 我们的 Source Sans 数字带宽脚横杠，且游戏内低分辨率下笔画糊开，间隙过小会明显拥挤，故放大到 6px。
	private static final float HEADER_LEFT = 24F;
	private static final float HEADER_TOP = 265F;
	private static final float HEADER_CODE_INK_HEIGHT = 26F;
	private static final float HEADER_ZH_INK_HEIGHT = 15F;
	private static final float HEADER_ZH_GAP = 6F;
	private static final float HEADER_ZH_STRETCH = 0.93F;
	private static final float HEADER_EXIT_INK_HEIGHT = 8F;
	private static final float HEADER_EXIT_STRETCH = 0.85F;
	private static final float HEADER_MAX_WIDTH = 115F;

	// 目的地正文：左对齐 x 43（镜像版右对齐 163-43=120），最大行宽 102
	private static final float CONTENT_LEFT = 43F;
	/** 绘制时单行最大宽度：超过则在绘制时水平压缩到该宽度。 */
	private static final float CONTENT_MAX_WIDTH = 102F;
	/** 中文换行宽度（超过则换行）。 */
	private static final float ZH_WRAP_WIDTH = 96F;
	/** 英文换行宽度（略大于绘制最大宽度：换行后单行再压缩，避免本可一行的句子被拆开）。 */
	private static final float EN_WRAP_WIDTH = 128F;
	private static final float HEADER_TO_CONTENT_GAP = 6.5F;
	private static final float SECTIONS_BOTTOM_LIMIT = 565F;

	private static final float ZH_INK_HEIGHT = 13F;
	private static final float ZH_STRETCH = 0.89F;
	private static final float EN_INK_HEIGHT = 9F;
	private static final float EN_STRETCH = 0.91F;
	private static final float ZH_LINE_GAP = 2.5F;
	private static final float ZH_TO_EN_GAP = 2.5F;
	private static final float EN_LINE_GAP = 1.5F;
	/** 同一出口内两个目的地之间的间距（上一段英文墨迹底 → 下一段中文墨迹顶）。 */
	private static final float GROUP_GAP = 9.5F;
	/** 多个出口段之间的间距。 */
	private static final float SECTION_GAP = 14F;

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
	 * @param flip        整版翻转标识：true 时整版水平镜像（箭头换位换向、文字右对齐）；上下箭头对称，不翻转
	 * @param arrowImage  该方向的箭头贴图（透明底，来自资源包/assets）；为 null 时回退为矢量箭头
	 * @param sections    所选出口段（顺序即显示顺序）；为空时绘制未配置占位提示
	 * @param zhRegular   中文常规字体（「出口」与中文目的地）
	 * @param zhBold      中文粗体（保留参数，当前版式未使用）
	 * @param sansRegular 英文字体（出口编号、Exit、英文目的地）
	 * @param sansBold    英文粗体（顶部大编号）
	 */
	public static BufferedImage render(int height, Arrow arrow, boolean flip, BufferedImage arrowImage, List<Section> sections,
			Font zhRegular, Font zhBold, Font sansRegular, Font sansBold) {
		try {
			final int h = Math.max(57, height);
			final int w = Math.max(16, Math.round(h * PANEL_ASPECT));
			final BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
			final Graphics2D g = image.createGraphics();
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
			g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);

			g.setColor(new Color(COLOR_BACKGROUND, true));
			g.fillRect(0, 0, w, h);

			final float sx = w / DESIGN_WIDTH;
			final float sy = h / DESIGN_HEIGHT;
			final Fonts fonts = new Fonts(zhRegular, zhBold, sansRegular, sansBold);
			final Arrow resolvedArrow = arrow == null ? Arrow.LEFT : arrow;
			// 整版镜像：翻转时版式位置整体镜像；上下箭头图形左右对称，不翻转
			final boolean mirror = flip && resolvedArrow != Arrow.UP && resolvedArrow != Arrow.DOWN;
			final List<Section> resolvedSections = sections == null ? Collections.emptyList() : sections;

			if (resolvedSections.isEmpty()) {
				drawArrow(g, resolvedArrow, arrowImage, mirror, sx, sy);
				drawPlaceholder(g, sx, sy, fonts);
				g.dispose();
				return image;
			}

			final String bigCode = bigCode(resolvedSections);
			if (!bigCode.isEmpty()) {
				drawBigCode(g, bigCode, mirror, sx, sy, fonts.sansBold());
			}
			drawArrow(g, resolvedArrow, arrowImage, mirror, sx, sy);
			drawSections(g, resolvedSections, mirror, sx, sy, fonts);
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

	// ─── 大编号 ──────────────────────────────────────────────────────

	private static void drawBigCode(Graphics2D g, String code, boolean mirror, float sx, float sy, Font sansBold) {
		Font font = fitFont(g, sansBold, "2A", BIG_CODE_INK_HEIGHT * sy);
		Rectangle2D bounds = visualBounds(g, font, code);
		if (bounds == null) {
			return;
		}
		final float maxWidth = BIG_CODE_MAX_WIDTH * sx;
		if (bounds.getWidth() > maxWidth) {
			final float ratio = maxWidth / (float) bounds.getWidth();
			if (ratio >= 0.55F) {
				font = font.deriveFont(AffineTransform.getScaleInstance(ratio, 1F));
			} else {
				font = font.deriveFont(font.getSize2D() * ratio);
			}
			bounds = visualBounds(g, font, code);
			if (bounds == null) {
				return;
			}
		}
		g.setColor(new Color(COLOR_INK, true));
		final float anchor = (mirror ? DESIGN_WIDTH - BIG_CODE_LEFT : BIG_CODE_LEFT) * sx;
		drawInk(g, font, code, bounds, anchor, mirror, BIG_CODE_TOP * sy);
	}

	// ─── 箭头 ────────────────────────────────────────────────────────

	/** 箭头贴图占位框（设计坐标）。mirror 时整版镜像：框贴到镜像位置且图形水平翻转。 */
	private static void drawArrow(Graphics2D g, Arrow arrow, BufferedImage arrowImage, boolean mirror, float sx, float sy) {
		if (arrowImage != null && drawArrowImage(g, arrowImage, mirror, sx, sy)) {
			return;
		}
		drawVectorArrow(g, arrow, mirror, sx, sy);
	}

	/**
	 * 把透明底箭头贴图按墨迹包围盒非等比缩放（左向基准 60×65）贴入箭头框。
	 * mirror 时框贴到整版镜像位置、图形水平翻转（翻转后的墨迹仍填满同一占位框）。
	 */
	private static boolean drawArrowImage(Graphics2D g, BufferedImage image, boolean mirror, float sx, float sy) {
		final int width = image.getWidth();
		final int height = image.getHeight();
		int minX = width;
		int minY = height;
		int maxX = -1;
		int maxY = -1;
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				if ((image.getRGB(x, y) >>> 24) > 16) {
					if (x < minX) {
						minX = x;
					}
					if (x > maxX) {
						maxX = x;
					}
					if (y < minY) {
						minY = y;
					}
					if (y > maxY) {
						maxY = y;
					}
				}
			}
		}
		if (maxX < minX || maxY < minY) {
			return false;
		}
		final float inkWidth = maxX - minX + 1F;
		final float inkHeight = maxY - minY + 1F;
		final float boxLeft = (mirror ? DESIGN_WIDTH - ARROW_LEFT - ARROW_WIDTH : ARROW_LEFT) * sx;
		final float boxTop = ARROW_TOP * sy;
		final float scaleX = ARROW_WIDTH * sx / inkWidth;
		final float scaleY = ARROW_HEIGHT * sy / inkHeight;

		final Object oldInterpolation = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		final AffineTransform transform = new AffineTransform();
		transform.translate(boxLeft, boxTop);
		if (mirror) {
			// 水平翻转：x = boxLeft - scaleX * (x_img - maxX)，翻转后墨迹 x=minX 落在框右缘
			transform.scale(-scaleX, scaleY);
			transform.translate(-maxX, -minY);
		} else {
			transform.scale(scaleX, scaleY);
			transform.translate(-minX, -minY);
		}
		g.drawImage(image, transform, null);
		if (oldInterpolation != null) {
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, oldInterpolation);
		}
		return true;
	}

	/** 矢量箭头（贴图缺失时的回退）：按参考图箭头外框 60×65 在框内绘制。mirror 时整版镜像（定位框 + 水平镜像图形）。 */
	private static void drawVectorArrow(Graphics2D g, Arrow arrow, boolean mirror, float sx, float sy) {
		g.setColor(new Color(COLOR_INK, true));
		final float boxLeft = (mirror ? DESIGN_WIDTH - ARROW_LEFT - ARROW_WIDTH : ARROW_LEFT) * sx;
		final float boxTop = ARROW_TOP * sy;
		final float bw = ARROW_WIDTH * sx;
		final float bh = ARROW_HEIGHT * sy;
		final AffineTransform old = g.getTransform();
		g.translate(boxLeft + bw / 2F, boxTop + bh / 2F);
		if (mirror) {
			g.scale(-1, 1);
		}
		// 归一化：框内 x ∈ [-30, 30]、y ∈ [-32.5, 32.5]
		g.scale(bw / 60F, bh / 65F);
		if (arrow == Arrow.TURN_BACK) {
			// 折返（掉头）箭头：右侧向下、底部 U 形弯折到左侧向下
			final Path2D.Float shaft = new Path2D.Float();
			shaft.moveTo(9F, 8F);
			shaft.lineTo(9F, -12F);
			shaft.curveTo(9F, -26F, -17F, -26F, -17F, -12F);
			shaft.lineTo(-17F, -4F);
			g.setStroke(new BasicStroke(10F, BasicStroke.CAP_BUTT, BasicStroke.JOIN_ROUND));
			g.draw(shaft);
			final Path2D.Float head = new Path2D.Float();
			head.moveTo(-30F, -4F);
			head.lineTo(-4F, -4F);
			head.lineTo(-17F, 18F);
			head.closePath();
			g.fill(head);
			g.setStroke(new BasicStroke(1F));
		} else {
			final double degrees = switch (arrow) {
				case LEFT -> 0D;
				case UP -> 90D;
				case DOWN -> 270D;
				case UP_LEFT -> 45D;
				case DOWN_LEFT -> -45D;
				case TURN_BACK -> 0D;
			};
			g.rotate(Math.toRadians(degrees));
			// 左向基准：V 形头（两臂 45°，水平投影宽 13）+ 水平杆（厚 10）
			final float tipX = -30F;
			final float backX = 30F;
			final float armEndY = 32.5F;
			final float armHalfThick = 4.6F;
			g.setStroke(new BasicStroke(armHalfThick * 2F, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
			final Path2D.Float arms = new Path2D.Float();
			arms.moveTo(backX, -armEndY + 6.5F);
			arms.lineTo(tipX + 4F, 0F);
			arms.lineTo(backX, armEndY - 6.5F);
			g.draw(arms);
			g.fill(new Rectangle2D.Float(-30F, -5F, 60F, 10F));
		}
		g.setTransform(old);
	}

	// ─── 出口段落 ────────────────────────────────────────────────────

	private static final int PART_HEADER = 0;
	private static final int PART_ZH = 1;
	private static final int PART_EN = 2;

	private record Part(int type, String text, float top) {
	}

	private static void drawSections(Graphics2D g, List<Section> sections, boolean mirror, float sx, float sy, Fonts fonts) {
		final Font headerCodeBase = fitFont(g, fonts.sansRegular(), "2A", HEADER_CODE_INK_HEIGHT * sy);
		final Font headerZhBase = fitFont(g, fonts.zhRegular(), "出口", HEADER_ZH_INK_HEIGHT * sy);
		final Font exitBase = fitFont(g, fonts.sansRegular(), "Exit", HEADER_EXIT_INK_HEIGHT * sy);
		final Font zhBase = fitFont(g, fonts.zhRegular(), "中山三路", ZH_INK_HEIGHT * sy);
		final Font enBase = fitFont(g, fonts.sansRegular(), "Zhongshan 3rd Rd.", EN_INK_HEIGHT * sy);
		final Font zhWrapFont = stretch(zhBase, ZH_STRETCH);
		final Font enWrapFont = stretch(enBase, EN_STRETCH);
		final float maxTextWidth = CONTENT_MAX_WIDTH * sx;

		// 布局：游标相对 HEADER_TOP（设计单位），每个 Part 记录墨迹顶
		final List<Part> parts = new ArrayList<>();
		float cursor = 0F;
		for (int si = 0; si < sections.size(); si++) {
			if (si > 0) {
				cursor += SECTION_GAP;
			}
			parts.add(new Part(PART_HEADER, sections.get(si).code(), cursor));
			cursor += HEADER_CODE_INK_HEIGHT + HEADER_TO_CONTENT_GAP;
			boolean firstDestination = true;
			for (final String rawDestination : sections.get(si).destinations()) {
				if (rawDestination == null || rawDestination.trim().isEmpty()) {
					continue;
				}
				if (!firstDestination) {
					cursor += GROUP_GAP;
				}
				firstDestination = false;
				final List<TextLine> lines = buildDestinationLines(g, rawDestination.trim(), sx, zhWrapFont, enWrapFont);
				for (int li = 0; li < lines.size(); li++) {
					final TextLine line = lines.get(li);
					parts.add(new Part(line.cjk() ? PART_ZH : PART_EN, line.text(), cursor));
					cursor += line.cjk() ? ZH_INK_HEIGHT : EN_INK_HEIGHT;
					if (li < lines.size() - 1) {
						final boolean nextCjk = lines.get(li + 1).cjk();
						if (line.cjk()) {
							cursor += nextCjk ? ZH_LINE_GAP : ZH_TO_EN_GAP;
						} else {
							cursor += EN_LINE_GAP;
						}
					}
				}
			}
		}

		final float available = Math.max(1F, SECTIONS_BOTTOM_LIMIT - HEADER_TOP);
		final float factor = cursor > available && cursor > 0F ? available / cursor : 1F;

		for (final Part part : parts) {
			final float top = (HEADER_TOP + part.top() * factor) * sy;
			switch (part.type()) {
				case PART_HEADER -> drawHeader(g, part.text(), headerCodeBase, headerZhBase, exitBase, top, factor, mirror, sx);
				case PART_ZH -> drawContentLine(g, zhBase, part.text(), ZH_STRETCH, top, factor, mirror, sx, maxTextWidth, false);
				case PART_EN -> drawContentLine(g, enBase, part.text(), EN_STRETCH, top, factor, mirror, sx, maxTextWidth, true);
				default -> {
				}
			}
		}
	}

	private static Font stretch(Font font, float xStretch) {
		return xStretch == 1F ? font : font.deriveFont(AffineTransform.getScaleInstance(xStretch, 1F));
	}

	/**
	 * 出口标题：粗体编号 + 常规体「出口」（顶部对齐）+ 常规体「Exit」（底边与编号底边对齐）。
	 * 左向版式：编号贴左 24，出口/Exit 贴编号右侧；镜像版式整体右对齐。
	 */
	private static void drawHeader(Graphics2D g, String code, Font codeBase, Font zhBase, Font exitBase,
			float top, float factor, boolean mirror, float sx) {
		Font codeFont = scaleFont(codeBase, factor);
		Font zhFont = stretch(scaleFont(zhBase, factor), HEADER_ZH_STRETCH);
		Font exitFont = stretch(scaleFont(exitBase, factor), HEADER_EXIT_STRETCH);
		Rectangle2D codeBounds = visualBounds(g, codeFont, code);
		Rectangle2D zhBounds = visualBounds(g, zhFont, "出口");
		Rectangle2D exitBounds = visualBounds(g, exitFont, "Exit");
		if (codeBounds == null) {
			return;
		}
		float gap = HEADER_ZH_GAP * sx * factor;
		float blockWidth = Math.max(zhBounds == null ? 0F : (float) zhBounds.getWidth(),
				exitBounds == null ? 0F : (float) exitBounds.getWidth());
		float total = (float) codeBounds.getWidth() + (blockWidth > 0F ? gap + blockWidth : 0F);
		final float maxWidth = HEADER_MAX_WIDTH * sx;
		if (total > maxWidth && total > 0F) {
			final float ratio = maxWidth / total;
			codeFont = codeFont.deriveFont(AffineTransform.getScaleInstance(
					codeBounds.getWidth() > 0 ? ratio : 1F, 1F));
			zhFont = zhFont.deriveFont(AffineTransform.getScaleInstance(ratio, 1F));
			exitFont = exitFont.deriveFont(AffineTransform.getScaleInstance(ratio, 1F));
			gap *= ratio;
			codeBounds = visualBounds(g, codeFont, code);
			zhBounds = visualBounds(g, zhFont, "出口");
			exitBounds = visualBounds(g, exitFont, "Exit");
			if (codeBounds == null) {
				return;
			}
			blockWidth = Math.max(zhBounds == null ? 0F : (float) zhBounds.getWidth(),
					exitBounds == null ? 0F : (float) exitBounds.getWidth());
		}
		final float codeWidth = (float) codeBounds.getWidth();
		final float codeHeight = (float) codeBounds.getHeight();
		g.setColor(new Color(COLOR_INK, true));
		if (!mirror) {
			final float codeLeft = HEADER_LEFT * sx;
			final float blockLeft = codeLeft + codeWidth + gap;
			drawInk(g, codeFont, code, codeBounds, codeLeft, false, top);
			if (zhBounds != null) {
				drawInk(g, zhFont, "出口", zhBounds, blockLeft, false, top);
			}
			if (exitBounds != null) {
				drawInk(g, exitFont, "Exit", exitBounds, blockLeft, false, top + codeHeight - (float) exitBounds.getHeight());
			}
		} else {
			final float codeRight = (DESIGN_WIDTH - HEADER_LEFT) * sx;
			final float blockRight = codeRight - codeWidth - gap;
			drawInk(g, codeFont, code, codeBounds, codeRight, true, top);
			if (zhBounds != null) {
				drawInk(g, zhFont, "出口", zhBounds, blockRight, true, top);
			}
			if (exitBounds != null) {
				drawInk(g, exitFont, "Exit", exitBounds, blockRight, true, top + codeHeight - (float) exitBounds.getHeight());
			}
		}
	}

	/** 正文行：中文左对齐（镜像右对齐）x 43；超宽时水平压窄到 102（不换行）。 */
	private static void drawContentLine(Graphics2D g, Font base, String text, float xStretch,
			float top, float factor, boolean mirror, float sx, float maxWidth, boolean compress) {
		Font font = scaleFont(base, factor);
		Rectangle2D plain = visualBounds(g, font, text);
		if (plain == null) {
			return;
		}
		float stretchNow = xStretch;
		if (compress && plain.getWidth() * stretchNow > maxWidth && plain.getWidth() > 0D) {
			stretchNow = maxWidth / (float) plain.getWidth();
		}
		font = stretch(font, stretchNow);
		final Rectangle2D bounds = visualBounds(g, font, text);
		if (bounds == null) {
			return;
		}
		g.setColor(new Color(COLOR_INK, true));
		final float anchor = (mirror ? DESIGN_WIDTH - CONTENT_LEFT : CONTENT_LEFT) * sx;
		drawInk(g, font, text, bounds, anchor, mirror, top);
	}

	/** 按墨迹包围盒放置：anchorX 在非镜像时为墨迹左缘，镜像时为墨迹右缘；top 为墨迹顶。 */
	private static void drawInk(Graphics2D g, Font font, String text, Rectangle2D bounds,
			float anchorX, boolean rightAlign, float top) {
		final float x = rightAlign
				? anchorX - (float) (bounds.getX() + bounds.getWidth())
				: anchorX - (float) bounds.getX();
		g.setFont(font);
		g.drawString(text, x, top - (float) bounds.getY());
	}

	// ─── 占位提示 ────────────────────────────────────────────────────

	private static void drawPlaceholder(Graphics2D g, float sx, float sy, Fonts fonts) {
		g.setColor(new Color(COLOR_HINT, true));
		final Font zhFont = stretch(fitFont(g, fonts.zhRegular(), "未选择出口", ZH_INK_HEIGHT * sy), ZH_STRETCH);
		final Font enFont = stretch(fitFont(g, fonts.sansRegular(), "No exit selected", EN_INK_HEIGHT * sy), EN_STRETCH);
		final Rectangle2D zb = visualBounds(g, zhFont, "未选择出口");
		if (zb != null) {
			drawInk(g, zhFont, "未选择出口", zb, CENTER_X * sx - (float) zb.getWidth() / 2F, false, 300F * sy);
		}
		final Rectangle2D eb = visualBounds(g, enFont, "No exit selected");
		if (eb != null) {
			drawInk(g, enFont, "No exit selected", eb, CENTER_X * sx - (float) eb.getWidth() / 2F, false, 330F * sy);
		}
	}

	// ─── 目的地文本拆分与换行 ────────────────────────────────────────

	private record TextLine(String text, boolean cjk) {
	}

	/**
	 * 拆分「中文|English」目的地并处理换行：中文按字换行（≤ 102），英文保持单行
	 * （超宽在绘制时横向压缩）；文本内的 {@code \n} 视为手动换行。
	 */
	private static List<TextLine> buildDestinationLines(Graphics2D g, String raw, float sx, Font zhFont, Font enFont) {
		final String visible = raw.split("\\|\\|", -1)[0];
		final String[] pieces = visible.split("\\|", -1);
		final List<TextLine> lines = new ArrayList<>();
		final float zhMaxWidth = ZH_WRAP_WIDTH * sx;
		final float enMaxWidth = EN_WRAP_WIDTH * sx;
		for (final String piece : pieces) {
			final String text = piece.trim();
			if (text.isEmpty()) {
				continue;
			}
			final boolean cjk = FontRenderUtils.containsCjk(text);
			for (final String forced : text.split("\n")) {
				final String part = forced.trim();
				if (part.isEmpty()) {
					continue;
				}
				if (cjk) {
					for (final String wrapped : wrapCjk(g, zhFont, part, zhMaxWidth)) {
						lines.add(new TextLine(wrapped, true));
					}
				} else {
					for (final String wrapped : wrapWords(g, enFont, part, enMaxWidth)) {
						lines.add(new TextLine(wrapped, false));
					}
				}
			}
		}
		return lines;
	}

	/** 英文按单词换行（每行 ≤ maxWidth；单个单词超宽时按字符硬断）。 */
	private static List<String> wrapWords(Graphics2D g, Font font, String text, float maxWidth) {
		final List<String> lines = new ArrayList<>();
		if (text.isEmpty()) {
			return lines;
		}
		if (textWidth(g, font, text) <= maxWidth) {
			lines.add(text);
			return lines;
		}
		final StringBuilder current = new StringBuilder();
		for (final String word : text.split(" ")) {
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

	/** 中文按字符宽度换行（每行 ≤ maxWidth）。 */
	private static List<String> wrapCjk(Graphics2D g, Font font, String text, float maxWidth) {
		final List<String> lines = new ArrayList<>();
		if (text.isEmpty()) {
			return lines;
		}
		if (textWidth(g, font, text) <= maxWidth) {
			lines.add(text);
			return lines;
		}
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

	// ─── 字形测量工具 ────────────────────────────────────────────────

	/** 按样本字符串的墨迹高度反推字体字号（像素）。 */
	private static Font fitFont(Graphics2D g, Font base, String sample, float targetInkHeight) {
		final Font probe = base.deriveFont(100F);
		final Rectangle2D bounds = visualBounds(g, probe, sample);
		if (bounds == null || bounds.getHeight() <= 0D) {
			return probe;
		}
		return base.deriveFont(100F * targetInkHeight / (float) bounds.getHeight());
	}

	private static Font scaleFont(Font font, float factor) {
		return factor == 1F ? font : font.deriveFont(font.getSize2D() * factor);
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
}
