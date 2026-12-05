package com.Nanbin.dev;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;

/** Regression measurements from the transparent output, independent of the renderer's font metrics. */
final class ReferenceInkTest {
	private ReferenceInkTest() {
	}

	static void check(File out) throws IOException {
		BufferedImage door = read(out, "15-reference-door"), map = read(out, "16-reference-map");
		boolean ok = measure("door/current", door, 1600, 0, 0, 1600, 200, 0x111111, false, 93, 52);
		ok &= measure("door/neighbor", door, 1600, 900, 315, 1600, 465, 0xFF0000, false, 61, 34);
		ok &= measure("map/normal", map, 2800, 2200, 0, 2800, 245, 0x111111, false, 28, 12);
		ok &= measure("map/current", map, 2800, 500, 0, 1000, 245, 0xFF0000, true, 32, 17);
		ok &= measure("map/transfer", map, 2800, 900, 310, 1400, 465, 0x111111, false, 17, 8);
		if (!ok) throw new AssertionError("Reference ink heights differ from the measured fascia; see rows above");
	}

	private static BufferedImage read(File out, String name) throws IOException {
		BufferedImage image = ImageIO.read(new File(out, name + ".png"));
		if (image == null || !image.getColorModel().hasAlpha() || image.getRGB(0, 0) >>> 24 != 0) {
			throw new AssertionError(name + " must be a transparent PNG");
		}
		return image;
	}

	/**
	 * 当站徽是唯一一块「填满」的色块：按连通域找出填充率最高的那块，把它的像素全部排除，
	 * 这样站名两行的墨迹就不会被徽盘或色带污染。
	 */
	private static boolean[][] badgeMask(BufferedImage image, int rgb, double scale, int ox, int oy) {
		final int w = image.getWidth(), h = image.getHeight();
		final boolean[][] seen = new boolean[h][w];
		final boolean[][] mask = new boolean[h][w];
		double bestFill = 0.5;
		for (int y = 0; y < h; y++) {
			for (int x = 0; x < w; x++) {
				if (seen[y][x]) continue;
				final int argb = image.getRGB(x, y);
				if ((argb >>> 24) < 128 || (argb & 0xFFFFFF) != rgb) continue;
				final int[] queue = new int[w * h * 2];
				int head = 0, tail = 0;
				queue[tail * 2] = x;
				queue[tail * 2 + 1] = y;
				tail++;
				seen[y][x] = true;
				int minx = x, maxx = x, miny = y, maxy = y, n = 0;
				final int[] cells = new int[w * h * 2];
				while (head < tail) {
					final int px = queue[head * 2], py = queue[head * 2 + 1];
					head++;
					cells[n * 2] = px;
					cells[n * 2 + 1] = py;
					n++;
					if (px < minx) minx = px;
					if (px > maxx) maxx = px;
					if (py < miny) miny = py;
					if (py > maxy) maxy = py;
					for (int dy = -1; dy <= 1; dy++) {
						for (int dx = -1; dx <= 1; dx++) {
							final int nx = px + dx, ny = py + dy;
							if (nx < 0 || nx >= w || ny < 0 || ny >= h || seen[ny][nx]) continue;
							final int c = image.getRGB(nx, ny);
							if ((c >>> 24) < 128 || (c & 0xFFFFFF) != rgb) continue;
							seen[ny][nx] = true;
							queue[tail * 2] = nx;
							queue[tail * 2 + 1] = ny;
							tail++;
						}
					}
				}
				final double fill = n / (double) ((maxx - minx + 1) * (maxy - miny + 1));
				if (fill > bestFill) {
					bestFill = fill;
					for (int i = 0; i < n; i++) mask[cells[i * 2 + 1]][cells[i * 2]] = true;
				}
			}
		}
		return mask;
	}

	private static boolean measure(String name, BufferedImage image, int panelWidth, int x0, int y0, int x1, int y1,
			int rgb, boolean excludeCurrentBadge, double expectedZh, double expectedEn) {
		final double scale = Math.min(image.getWidth() / (double) panelWidth, image.getHeight() / 465D);
		final int ox = (image.getWidth() - (int) Math.round(panelWidth * scale)) / 2;
		final int oy = (image.getHeight() - (int) Math.round(465 * scale)) / 2;
		final double angle = Math.toRadians(panelWidth == 1600 ? 0 : 30);
		final double sin = Math.sin(angle), cos = Math.cos(angle);
		final boolean[][] badge = excludeCurrentBadge ? badgeMask(image, rgb, scale, ox, oy) : null;
		// Sort pixel centres on the baseline normal; the largest ink-free gap separates the two rows.
		double[] normal = new double[1024];
		int count = 0;
		for (int y = oy + (int) (y0 * scale); y < oy + Math.round(y1 * scale); y++) {
			for (int x = ox + (int) (x0 * scale); x < ox + Math.round(x1 * scale); x++) {
				int argb = image.getRGB(x, y);
				if ((argb >>> 24) < 128 || (argb & 0xFFFFFF) != rgb) continue;
				if (badge != null && badge[y][x]) continue;
				double dx = (x + 0.5 - ox) / scale, dy = (y + 0.5 - oy) / scale;
				if (count == normal.length) normal = Arrays.copyOf(normal, count * 2);
				normal[count++] = -sin * dx + cos * dy;
			}
		}
		if (count < 2) throw new AssertionError(name + ": missing ink");
		Arrays.sort(normal, 0, count);
		int split = 1;
		for (int i = 2; i < count; i++) {
			if (normal[i] - normal[i - 1] > normal[split] - normal[split - 1]) split = i;
		}
		double zh = normal[split - 1] - normal[0] + 1 / scale;
		double en = normal[count - 1] - normal[split] + 1 / scale;
		double tolerance = panelWidth == 1600 ? 3 : 2 + 0.5 / scale; // reference uncertainty + half a texture pixel
		boolean ok = Math.abs(zh - expectedZh) <= tolerance && Math.abs(en - expectedEn) <= tolerance && zh > 1.45 * en;
		System.out.printf(Locale.ROOT, "%s ink: %.1f/%.1f mm, zh/en %.2f (reference %.0f/%.0f ±%.1f mm) %s%n",
				name, zh, en, zh / en, expectedZh, expectedEn, tolerance, ok ? "OK" : "FAIL");
		return ok;
	}
}
