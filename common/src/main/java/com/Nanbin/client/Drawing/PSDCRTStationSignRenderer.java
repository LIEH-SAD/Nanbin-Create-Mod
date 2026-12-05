package com.Nanbin.client.Drawing;

import com.Nanbin.client.RouteMap.RouteMapGenerator;
import com.Nanbin.client.RouteMap.RoundMapDrawingInverse;
import net.minecraft.client.texture.NativeImage;

import java.awt.*;
import java.awt.image.BufferedImage;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;

import static com.Nanbin.Init.LOGGER;

public final class PSDCRTStationSignRenderer {

	private static final int BADGE_DIAMETER_MM = 161;
	private static final int BADGE_STROKE_PT = 18;
	private static final int BADGE_NUMBER_PT = 215;
	private static final float ARROW_SLANT_BAR_RATIO = 1.2F;
	private static final int NON_TRAVEL_COLOR = 0xFF68645E;
	private static final float NAME_ZONE_WIDTH_RATIO = 0.94F;
	private static final float NAME_TOP_RATIO = 0.03F;
	private static final float NAME_BADGE_GAP_RATIO = 0.005F;
	private static final float SIDE_NAME_GAP_RATIO = 0.02F;
	private static final float NAME_BOTTOM_MARGIN_RATIO = 0.02F;

	private PSDCRTStationSignRenderer() {
	}

	public static NativeImage render(String stationName, String prevStationName, String nextStationName, String routeNumber, String stationNumber,
			int lineColor, int textColor, float groupWidth, float bandHeight,
			Font rawFont, Font circleNumberFont, int fontSize, int prevFontSize, int badgeFontSize,
			float latinFontRatio, float gapRatio, boolean reverse) {
		return render(stationName, prevStationName, nextStationName, routeNumber, stationNumber, lineColor, textColor, groupWidth, bandHeight, rawFont, rawFont, circleNumberFont, fontSize, prevFontSize, badgeFontSize, latinFontRatio, gapRatio, reverse);
	}

	public static NativeImage render(String stationName, String prevStationName, String nextStationName, String routeNumber, String stationNumber,
			int lineColor, int textColor, float groupWidth, float bandHeight,
			Font rawFont, Font latinRawFont, Font circleNumberFont, int fontSize, int prevFontSize, int badgeFontSize,
			float latinFontRatio, float gapRatio, boolean reverse) {
		final BufferedImage image = renderImage(stationName, prevStationName, nextStationName, routeNumber, stationNumber, lineColor, textColor, groupWidth, bandHeight, rawFont, latinRawFont, circleNumberFont, fontSize, prevFontSize, badgeFontSize, latinFontRatio, gapRatio, reverse, FontRenderUtils.getTextureHeight());
		return image == null ? null : FontRenderUtils.toNativeImage(image);
	}

	public static BufferedImage renderImage(String stationName, String prevStationName, String nextStationName, String routeNumber, String stationNumber,
			int lineColor, int textColor, float groupWidth, float bandHeight,
			Font rawFont, Font latinRawFont, Font circleNumberFont, int fontSize, int prevFontSize, int badgeFontSize,
			float latinFontRatio, float gapRatio, boolean reverse, int baseHeight) {
		try {
			// 先按设计尺寸排版，再适配游戏中的吊板比例。
			final int H = CRTFasciaLayout.HEIGHT_MM;
			final int W = CRTFasciaLayout.STATION_SIGN_WIDTH_MM;

			final BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_ARGB);
			final Graphics2D g = img.createGraphics();
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

			final Color lineAwt = new Color(lineColor | 0xFF000000, true);
			final Color textAwt = new Color(textColor, true);
			final Color nonTravelAwt = new Color(NON_TRAVEL_COLOR, true);

			final int badgeCx = W / 2;
			final int barH = CRTFasciaLayout.ARROW_HEIGHT_MM;
			final int barTop = H - CRTFasciaLayout.ARROW_BOTTOM_MM - barH;
			final int badgeCy = barTop + barH / 2;
			final int badgeR = Math.round(BADGE_DIAMETER_MM / 2F);
			// 两段色带在圆心相接，由圆徽及透明描边分隔。
			final int triW = Math.max(2, Math.round(barH * ARROW_SLANT_BAR_RATIO));
			final int leftBarX0 = CRTFasciaLayout.ARROW_SIDE_MM;
			final int leftBarX1 = badgeCx;
			final int rightBarX0 = badgeCx;
			final int tipX = W - CRTFasciaLayout.ARROW_SIDE_MM;
			final boolean hasNext = nextStationName != null && !nextStationName.isEmpty();

			final int rightBarX1 = hasNext ? tipX - triW : tipX;

			// 站名：底边贴住圆徽顶部，只留一道窄缝 —— 实拍里站名/拼音几乎压在圆徽上
			final int badgeTop = badgeCy - Math.round(badgeR * 1.05F);
			final int nameZoneTop = Math.round(H * NAME_TOP_RATIO);
			final int nameZoneBottom = badgeTop - Math.round(H * NAME_BADGE_GAP_RATIO);
			final int nameZoneH = Math.max(1, nameZoneBottom - nameZoneTop);
			final int nameZoneW = Math.round(W * NAME_ZONE_WIDTH_RATIO);
			drawName(g, CRTFasciaType.DOOR_CURRENT, stationName, rawFont, latinRawFont, textAwt,
					W / 2, nameZoneBottom, nameZoneW, nameZoneH, 0, true);

			// 线路色带：行进方向（下一站一侧）用线路色；非行进方向（上一站一侧）用 #68645E，且不画箭头
			g.setColor(nonTravelAwt);
			fillRectMirrored(g, leftBarX0, leftBarX1, barTop, barH, reverse, W);
			g.setColor(lineAwt);
			fillRectMirrored(g, rightBarX0, rightBarX1, barTop, barH, reverse, W);
			if (hasNext) {
				// 箭头：色带末端斜切收尖，下缘最长、斜边落到色带上缘，与实拍一致
				final Polygon tip = new Polygon();
				tip.addPoint(mx(rightBarX1, reverse, W), barTop);
				tip.addPoint(mx(rightBarX1, reverse, W), barTop + barH);
				tip.addPoint(mx(tipX, reverse, W), barTop + barH);
				g.fillPolygon(tip);
			}

			// 圆徽：线路色圆底，原白色区域挖空。
			final float fittedBadgeFontSize = Math.min(CRTFasciaLayout.ptToMm(BADGE_NUMBER_PT), badgeR * 0.66F);
			// 圆徽里的线路号与站号用粗体：设计原图笔画/字高 0.167，常规字重只有 0.118，明显偏细
			RoundMapDrawingInverse.draw(g, badgeCx, badgeCy, badgeR, Math.round(CRTFasciaLayout.ptToMm(BADGE_STROKE_PT)), lineAwt, lineAwt,
					circleNumberFont.deriveFont(Font.BOLD, fittedBadgeFontSize), rawFont.deriveFont(Font.BOLD, fittedBadgeFontSize),
					RouteMapGenerator.cleanRouteNumber(routeNumber), stationNumber, true);

			// 上一站名
			final int sideNameTop = barTop + barH + Math.round(H * SIDE_NAME_GAP_RATIO);
			final int sideNameH = Math.max(1, H - Math.round(H * NAME_BOTTOM_MARGIN_RATIO) - sideNameTop);
			final int prevAnchorX = mx(leftBarX0, reverse, W);
			final int nextAnchorX = mx(tipX, reverse, W);
			drawName(g, CRTFasciaType.DOOR_NEIGHBOR, prevStationName, rawFont, latinRawFont, nonTravelAwt,
					prevAnchorX, sideNameTop + sideNameH / 2, leftBarX1 - leftBarX0, sideNameH, reverse ? 1 : -1, false);
			drawName(g, CRTFasciaType.DOOR_NEIGHBOR, nextStationName, rawFont, latinRawFont, lineAwt,
					nextAnchorX, sideNameTop + sideNameH / 2, tipX - rightBarX0, sideNameH, reverse ? -1 : 1, false);

			g.dispose();
			return CRTFasciaLayout.fitPanel(img, groupWidth, bandHeight, baseHeight);
		} catch (Exception e) {
			LOGGER.error("Failed to render PSD station sign for \"{}\" / \"{}\"", stationName, prevStationName, e);
			return null;
		}
	}

	private static void drawName(Graphics2D g, CRTFasciaType type, String text, Font cjk, Font latin, Color color,
			int x, int y, int width, int height, int align, boolean bottomAnchor) {
		final Shape label = type.label(g, text, cjk, latin, align, width, false);
		final Rectangle2D ink = label.getBounds2D();
		if (ink.isEmpty()) return;
		final double scale = Math.min(1, Math.min(width / ink.getWidth(), height / ink.getHeight()));
		final AffineTransform at = AffineTransform.getTranslateInstance(x, y - scale * (bottomAnchor ? ink.getMaxY() : ink.getCenterY()));
		at.scale(scale, scale);
		g.setColor(color);
		g.fill(at.createTransformedShape(label));
	}

	private static void fillRect(Graphics2D g, int x, int y, int w, int h) {
		if (w > 0 && h > 0) {
			g.fillRect(x, y, w, h);
		}
	}

	private static int mx(int x, boolean reverse, int w) {
		return reverse ? w - x : x;
	}

	private static void fillRectMirrored(Graphics2D g, int x0, int x1, int y, int h, boolean reverse, int w) {
		final int a = mx(x0, reverse, w);
		final int b = mx(x1, reverse, w);
		fillRect(g, Math.min(a, b), y, Math.abs(b - a), h);
	}
}
