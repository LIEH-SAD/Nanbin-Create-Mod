package com.Nanbin.client.Drawing;

import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Shape;
import java.awt.font.FontRenderContext;
import java.awt.font.TextLayout;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.List;

/** Visible ink on the 465 mm CRT fascia, before fitting the whole panel. */
enum CRTFasciaType {
	// Chinese nominal pt; sample pair, measured Chinese/English ink heights and gap in mm.
	DOOR_CURRENT(274F, "两路口", "Lianglukou", 93F, 52F, 10F),
	DOOR_NEIGHBOR(176.5F, "七星岗", "Qixinggang", 61F, 34F, 8F),
	MAP_NORMAL(76.5F, "朝天门", "Chaotianmen", 28F, 12F, 3F),
	MAP_CURRENT(95.6F, "两路口", "Lianglukou", 32F, 17F, 3F),
	TRANSFER(50.6F, "换乘", "Transfer", 17F, 8F, 2F);

	private final float cjkPt, cjkInk, latinInk, gap;
	private final String cjkSample, latinSample;

	CRTFasciaType(float cjkPt, String cjkSample, String latinSample, float cjkInk, float latinInk, float gap) {
		this.cjkPt = cjkPt;
		this.cjkSample = cjkSample;
		this.latinSample = latinSample;
		this.cjkInk = cjkInk;
		this.latinInk = latinInk;
		this.gap = gap;
	}

	// align: -1 left, 0 centre, 1 right. Bottom of the last line is y=0.
	Shape label(Graphics2D g, String name, Font cjkFace, Font latinFace, int align, double wrapWidth, boolean wrapToCjk) {
		final Path2D path = new Path2D.Double();
		if (name == null || name.isEmpty()) return path;
		final StringBuilder zh = new StringBuilder(), en = new StringBuilder();
		for (String part : name.split("\\|")) {
			part = part.trim();
			if (part.isEmpty()) continue;
			if (FontRenderUtils.containsCjk(part)) zh.append(part);
			else { if (en.length() > 0) en.append(' '); en.append(part); }
		}
		final FontRenderContext frc = g.getFontRenderContext();
		final Font chinese = calibrated(cjkFace, cjkSample, cjkInk, frc);
		Font english = calibrated(latinFace == null ? cjkFace : latinFace, latinSample, latinInk, frc);
		final List<Shape> rows = new ArrayList<>();
		if (zh.length() > 0) {
			final Shape row = new TextLayout(zh.toString(), chinese, frc).getOutline(null);
			rows.add(row);
			final Rectangle2D ink = row.getBounds2D();
			if (wrapToCjk && ink.getWidth() > 0) wrapWidth = Math.min(wrapWidth, ink.getWidth());
			if (en.length() > 0 && ink.getHeight() > 0) {
				final double actual = new TextLayout(en.toString(), english, frc).getBounds().getHeight();
				final double limit = ink.getHeight() * 0.68;
				if (actual > limit) english = english.deriveFont((float) (english.getSize2D() * limit / actual));
			}
		}
		if (en.length() > 0) {
			String line = "";
			for (String word : en.toString().split("\\s+")) {
				final String candidate = line.isEmpty() ? word : line + " " + word;
				if (!line.isEmpty() && new TextLayout(candidate, english, frc).getAdvance() > wrapWidth) {
					rows.add(new TextLayout(line, english, frc).getOutline(null));
					line = word;
				} else line = candidate;
			}
			rows.add(new TextLayout(line, english, frc).getOutline(null));
		}
		double bottom = 0;
		for (int i = rows.size() - 1; i >= 0; i--) {
			final Shape row = rows.get(i);
			final Rectangle2D ink = row.getBounds2D();
			final double anchor = align < 0 ? ink.getMinX() : align > 0 ? ink.getMaxX() : ink.getCenterX();
			path.append(AffineTransform.getTranslateInstance(-anchor, bottom - ink.getMaxY()).createTransformedShape(row), false);
			bottom -= ink.getHeight() + gap;
		}
		return path;
	}

	private Font calibrated(Font face, String sample, float target, FontRenderContext frc) {
		final Font nominal = face.deriveFont(Font.PLAIN, CRTFasciaLayout.ptToMm(cjkPt));
		final double ink = new TextLayout(sample, nominal, frc).getBounds().getHeight();
		return ink > 0 ? nominal.deriveFont((float) (nominal.getSize2D() * target / ink)) : nominal;
	}
}
