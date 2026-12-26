package com.Nanbin.client.Drawing;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

final class CRTFasciaLayout {
	static final int STATION_SIGN_WIDTH_MM = 1600;
	static final int LINE_MAP_WIDTH_MM = 1400 * 2;
	static final int HEIGHT_MM = 465;
	static final int ARROW_HEIGHT_MM = 60;
	static final int ARROW_SIDE_MM = 100;
	static final int ARROW_BOTTOM_MM = 158;
	static final double LABEL_ANGLE = Math.toRadians(30);
	static final double STATION_NAME_ANGLE = Math.toRadians(45);

	private CRTFasciaLayout() {
	}

	static float ptToMm(float pt) {
		return pt * 25.4F / 72F;
	}

	static BufferedImage fitPanel(BufferedImage design, float groupWidth, float bandHeight, int baseHeight) {
		final double aspect = groupWidth / (double) bandHeight;
		final int height = Math.max(1, Math.min(Math.min(baseHeight, 768), (int) (8192 / aspect)));
		final int width = Math.max(1, Math.min(8192, (int) Math.round(height * aspect)));
		final double scale = Math.min(width / (double) design.getWidth(), height / (double) design.getHeight());
		final int drawWidth = Math.max(1, (int) Math.round(design.getWidth() * scale));
		final int drawHeight = Math.max(1, (int) Math.round(design.getHeight() * scale));
		final BufferedImage panel = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
		final Graphics2D g = panel.createGraphics();
		try {
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g.drawImage(design, (width - drawWidth) / 2, (height - drawHeight) / 2, drawWidth, drawHeight, null);
		} finally {
			g.dispose();
		}
		return panel;
	}
}
