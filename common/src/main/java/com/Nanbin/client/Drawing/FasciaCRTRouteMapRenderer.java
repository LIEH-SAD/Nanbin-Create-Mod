package com.Nanbin.client.Drawing;

import com.Nanbin.client.RouteMap.RoundMapDrawingInverse;
import com.Nanbin.mapping.MtrData;
import net.minecraft.client.texture.NativeImage;

import java.awt.*;
import java.awt.geom.*;
import java.awt.font.TextLayout;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

import static com.Nanbin.Init.LOGGER;

public final class FasciaCRTRouteMapRenderer {

	private FasciaCRTRouteMapRenderer() {
	}

	private static final float BAND_HEIGHT_RATIO = CRTFasciaLayout.ARROW_HEIGHT_MM / (float) CRTFasciaLayout.HEIGHT_MM;
	private static final float NORMAL_NUMBER_PT = 77.6F;
	private static final float CURRENT_NUMBER_PT = 142.6F;
	private static final float EDGE_MARGIN_RATIO = 0.5F;
	private static final float MARGIN_RATIO = 0.78F;
	private static final float END_BEVEL_RATIO = 1F;
	private static final float PLAIN_DIAMETER_PITCH_RATIO = 0.5F;
	private static final float PLAIN_DIAMETER_BAND_RATIO = (52F / CRTFasciaLayout.ARROW_HEIGHT_MM);
	// 设计原图实测（1mm = 0.5875px，即 1px = 1.7021mm）：普通站圆 Ø52mm、圆心在带上缘上方 40.9mm；
	// 当站徽 Ø98.7mm、徽心比普通站圆心低 16.2mm、徽底压入带内 24.7mm、徽周白缝 5.1mm；
	// 斜槽顶宽 22.1mm、深 23.8mm；换乘圆心落在带上缘下方 102mm。
	private static final float CURRENT_DIAMETER_RATIO = 98.7F / 52F;
	private static final float CIRCLE_ABOVE_RATIO = 40.9F / 60F;
	private static final float CURRENT_DROP_RATIO = 16.2F / 60F;
	private static final float BADGE_MOAT_RATIO = 5.1F / 60F;
	private static final float RING_RATIO = 0.035F;
	private static final float NODE_FONT_RADIUS_RATIO = 0.75F;
	private static final float NOTCH_WIDTH_RATIO = 22.1F / 60F;
	private static final float NOTCH_DEPTH_RATIO = 23.8F / 60F;
	private static final float BRANCH_LINE_RATIO = 1.06F;
	private static final float BRANCH_FILLET_RATIO = 0.25F;
	private static final float NAME_ANCHOR_GAP_RATIO = 0.14F;
	private static final float EDGE_SAFE_RATIO = 0.55F;
	private static final float BRANCH_FIRST_AFTER_FOOT_BH = 2.1F;
	private static final float NAME_EDGE_PADDING = 2F;
	private static final float NAME_PITCH_FILL_RATIO = 0.92F;
	private static final float STUB_SLOPE = 1F;
	private static final float STUB_START_RATIO = 0F;
	private static final float STUB_DEPTH_RATIO = 0.75F;
	private static final float STUB_LINE_RATIO = 0.25F;
	private static final float STUB_TOP_OFFSET_RATIO = CIRCLE_ABOVE_RATIO;
	private static final float STUB_OUTLINE_RATIO = 0.03F;
	private static final float BADGE_RADIUS_RATIO = 23.85F / 60F;
	private static final float BADGE_FONT_RATIO = 0.42F;
	// 换乘圆心落在带上缘下方 102mm（设计原图里所有换乘圆在同一条水平线上）
	private static final float TRANSFER_CIRCLE_DROP_RATIO = 102F / 60F;
	private static final int MAX_INTERCHANGE_STUBS = 3;
	private static final float TRANSFER_ANCHOR_RATIO = 2.35F;
	private static final int GREY_COLOR = 0xFF68645E;
	private static final String TRANSFER_LABEL = "换乘";
	private static final String TRANSFER_LATIN = "Transfer";
	private static final float HALF_SQRT_2 = 0.7071068F;
	private static final float NAME_STRIP_BH = 1.4F;
	private static final float BRANCH_PITCH_BH = 4.4F;
	private static final float BRANCH_STUB_DEPTH_RATIO = 0.3F;
	private static final int MAX_BRANCHES = 3;
	private static final float BAND_TO_NAME_BH = 0.5F + CIRCLE_ABOVE_RATIO + PLAIN_DIAMETER_BAND_RATIO / 2F + NAME_ANCHOR_GAP_RATIO;
	private static final float BRANCH_TOTAL_BH = 2F * EDGE_MARGIN_RATIO + NAME_STRIP_BH + BAND_TO_NAME_BH + BRANCH_PITCH_BH + 0.5F;
	// 环线（胶囊）：两条线带在上下各占一条，两端半圆接上
	private static final float LOOP_BAND_RATIO = 0.062F;
	private static final float LOOP_GAP_RATIO = 0.33F;
	private static final float LOOP_MIN_GAP_BH = 2.6F;
	private static final float LOOP_NAME_SPACE_BH = 2F;
	private static final float LOOP_END_INSET_BH = 0.6F;
	private static final int MIN_LOOP_STATIONS = 4;

	public static NativeImage render(LineMapData data, float groupBlocks, float bandHeight,
			Font nameFont, int nameFontSize, Font numberFont, int numberFontSize,
			float latinFontRatio, float gapRatio, int textColor, boolean reverse) {
		final BufferedImage image = renderImage(data, groupBlocks, bandHeight,
				Math.round(FontRenderUtils.getTextureHeight() * bandHeight / 0.96F),
				nameFont, nameFontSize, numberFont, numberFontSize, latinFontRatio, gapRatio, textColor, reverse);
		return image == null ? null : FontRenderUtils.toNativeImage(image);
	}

	public static BufferedImage renderImage(LineMapData data, float groupBlocks, float bandHeight, int baseHeight,
			Font nameFont, int nameFontSize, Font numberFont, int numberFontSize,
			float latinFontRatio, float gapRatio, int textColor, boolean reverse) {
		try {
			final int stationCount = data.stations().size();
			if (stationCount == 0) {
				return null;
			}
			// 本站下标
			final int currentIndex = Math.max(0, Math.min(stationCount - 1, data.currentIndex()));
			final List<LineMapData.Branch> branches = data.branches().size() > MAX_BRANCHES
					? data.branches().subList(0, MAX_BRANCHES) : data.branches();
			final boolean hasBranch = !branches.isEmpty();
			final boolean branchTransfers = branches.stream().anyMatch(branch -> hasTransfers(
					branch.afterStations().isEmpty() ? branch.beforeStations() : branch.afterStations()));
			final float branchTransferSpace = branchTransfers ? 2.5F : 0F;

			final int w = CRTFasciaLayout.LINE_MAP_WIDTH_MM;
			final int h = CRTFasciaLayout.HEIGHT_MM;

			final BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
			final Graphics2D g = img.createGraphics();
			g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
			g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
			g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

			final Color lineAwt = new Color(data.lineColor() | 0xFF000000, true);
			final Color textAwt = new Color(textColor, true);
			final Color greyAwt = new Color(GREY_COLOR, true);

			// 不铺底色：吊板（CRT_PSD_TOP）自带面板贴图，线路图直接透明叠在上面。

			// 环线画成两端半圆的胶囊：上下两条线带，站名分别在胶囊外侧
			if (data.loop() && stationCount >= MIN_LOOP_STATIONS) {
				drawLoop(g, data, w, h, lineAwt, textAwt, nameFont, numberFont, reverse);
				g.dispose();
				return CRTFasciaLayout.fitPanel(img, groupBlocks, bandHeight, baseHeight);
			}

			// 端头预留
			final float hMargin = CRTFasciaLayout.ARROW_SIDE_MM; // 内容整体居中
			// 有支线时整张图按比例缩小
			final float bandRatio = hasBranch ? Math.min(BAND_HEIGHT_RATIO, 1F / (BRANCH_TOTAL_BH + branchTransferSpace)) : BAND_HEIGHT_RATIO;
			final float stubDepthRatio = hasBranch ? BRANCH_STUB_DEPTH_RATIO : STUB_DEPTH_RATIO;
			float bh = h * bandRatio;
			float margin = bh * MARGIN_RATIO;
			float inset = 0F;
			float insetRight = 0F;
			float lineEnd = lineEndOf(w, hMargin, 0F);
			// 末站离线带端头的安全距离
			float safeRight = margin + bh * (END_BEVEL_RATIO + EDGE_SAFE_RATIO);
			float pitch = pitchOf(lineEnd, hMargin, margin + inset, safeRight, stationCount);
			float rowPitch = 0F;
			final boolean forkAtFirst = forkAtFirst(branches);
			for (int pass = 0; pass < 4; pass++) {
				bh = Math.min(h * bandRatio, pitch * PLAIN_DIAMETER_PITCH_RATIO / PLAIN_DIAMETER_BAND_RATIO);
				margin = Math.max(bh * MARGIN_RATIO, bh * EDGE_SAFE_RATIO);
				// 折行行距
				rowPitch = Math.min(bh * BRANCH_PITCH_BH, (rowSpaceOf(h, bh) - bh * branchTransferSpace) / Math.max(1, branches.size()));
				inset = leftNotchInset(bh, margin, data, currentIndex, forkAtFirst);
				// 换乘斜带现在朝行进方向斜下，圆徽落在线带右前方，末站要向右多留一段
				insetRight = rightStubInset(bh, margin, stubDepthRatio, data);
				lineEnd = lineEndOf(w, hMargin, 0F);
				safeRight = margin + bh * (END_BEVEL_RATIO + EDGE_SAFE_RATIO);
				pitch = pitchOf(lineEnd, hMargin, margin + inset, safeRight + insetRight, stationCount);
				// 支线折行朝右下走，会占掉第二行右侧一段；如果右侧放不下支线车站，
				// 就把主线站距整体缩小（站距仍然一致），把分叉站连同折行落脚点一起往左挪，
				// 而不是让支线车站挤成一团。
				for (int k = 0; k < branches.size(); k++) {
					final LineMapData.Branch br = branches.get(k);
					final int cnt = br.afterStations().isEmpty() ? br.beforeStations().size() : br.afterStations().size();
					final int fi = Math.max(0, Math.min(stationCount - 1, br.forkIndex()));
					if (cnt <= 0 || fi <= 0) {
						continue;
					}
					final float foldFoot = branchHalfOf(bh) + Math.max(bh, rowPitch) + bh;
					final float need = bh * BRANCH_FIRST_AFTER_FOOT_BH
							+ (cnt - 1) * bh * PLAIN_DIAMETER_PITCH_RATIO / PLAIN_DIAMETER_BAND_RATIO;
					final float cap = (lineEnd - hMargin - margin - inset - insetRight - safeRight - foldFoot - need) / fi;
					pitch = Math.min(pitch, Math.max(bh * PLAIN_DIAMETER_PITCH_RATIO / PLAIN_DIAMETER_BAND_RATIO, cap));
				}
			}

			// 主线带：没有支线时居中；有支线时自上而下按「留白 + 站名条 + 站圆 + 线带」排，把下方留给支线
			final float bandCy = hasBranch ? bh * (EDGE_MARGIN_RATIO + NAME_STRIP_BH + BAND_TO_NAME_BH) : h - CRTFasciaLayout.ARROW_BOTTOM_MM - bh / 2F;
			final float bandTop = bandCy - bh / 2F;
			final float bandBottom = bandCy + bh / 2F;
			final float bevel = bh * END_BEVEL_RATIO;
			final float circleR = bh * PLAIN_DIAMETER_BAND_RATIO / 2F;
			final float ringW = Math.max(1F, bh * RING_RATIO);
			final float circleCy = bandTop - bh * CIRCLE_ABOVE_RATIO;
			// 当站徽（设计原图）：徽盘比普通站圆大，但不再沿 45° 轴往左上退——
			// 徽心比普通站圆心低 16.2mm，徽盘直接压进色带，徽底压入带内约 24.7mm；
			// 徽周留 5.1mm 空当（把色带剪开的白缝，不是画上去的白圈）。
			final float currentR = circleR * CURRENT_DIAMETER_RATIO;
			final float currentCy = circleCy + bh * CURRENT_DROP_RATIO;
			final float currentMoatR = currentR + bh * BADGE_MOAT_RATIO;

			final float[] cx = new float[stationCount];
			for (int i = 0; i < stationCount; i++) {
				cx[i] = stationCount > 1 ? hMargin + margin + inset + i * pitch : (hMargin + lineEnd) / 2F;
			}

			// 每一站那条 45° 线：过站圆圆心、方向与斜槽／换乘斜带／端头斜切一致。
			// 线在带上缘的交点就是本站斜槽的中心，也是换乘斜带的起点，
			// 「站名 → 站序号 → 站斜槽 → 换乘斜带」全在同一条直线上。
			final float[] slotCx = new float[stationCount];
			for (int i = 0; i < stationCount; i++) {
				final float centreY = i == currentIndex ? currentCy : circleCy;
				slotCx[i] = cx[i] + (bandTop - centreY);
			}

			// 支线
			final List<BranchLayout> layouts = new ArrayList<>();
			final float[] forkTopX = new float[stationCount];
			for (int k = 0; k < branches.size(); k++) {
				final LineMapData.Branch branch = branches.get(k);
				// 支线专属车站在分叉站前方就用正向序，只在反方向就用反序
				final List<LineMapData.Station> branchStations = branch.afterStations().isEmpty()
						? reversed(branch.beforeStations()) : branch.afterStations();
				if (branchStations.isEmpty()) {
					continue;
				}
				final int count = branchStations.size();
				final int forkIndex = Math.max(0, Math.min(stationCount - 1, branch.forkIndex()));
				final float rowCy = bandCy + (k + 1F) * rowPitch;
				final float rowTop = rowCy - bh / 2F;
				final float rowBottom = rowCy + bh / 2F;
				// 折行斜带正对分叉站中心、以 45° 穿过主线带，再折到第二行，
				// 方向和斜槽／换乘斜带／端头斜切完全一致（左上 → 右下），整张图只有一个斜向。
				final float forkX = cx[forkIndex];
				final float branchHalf = Math.max(1F, bh * BRANCH_LINE_RATIO) * HALF_SQRT_2;
				final float run = Math.max(bh, rowTop - bandTop);
				// 折行段落到第二行时，斜带左缘／右缘的横坐标
				final float footLeft = forkX - branchHalf + run;
				final float footRight = forkX + branchHalf + run;
				// 折行一路斜到第二行下缘，左缘正好接上第二行带的下缘；并集就是一个简单多边形：
				//   A 带上缘左 → B 带上缘右 → 折行右缘 → 内角圆角 → 第二行带上缘 → 右端斜切
				//   → 第二行带下缘往回 → 外角圆角 → 折行左缘回到 A
				// 两个角用二次贝塞尔（控制点在角点上）削圆，曲线与两条边相切。
				final float fr = Math.max(1F, bh * BRANCH_FILLET_RATIO);
				final Path2D ribbon = new Path2D.Float();
				ribbon.moveTo(forkX - branchHalf, bandTop);
				ribbon.lineTo(forkX + branchHalf, bandTop);
				// 折行右缘 → 内角（与第二行带上缘相交）
				ribbon.lineTo(footRight - fr * HALF_SQRT_2, rowTop - fr * HALF_SQRT_2);
				ribbon.quadTo(footRight, rowTop, footRight + fr, rowTop);
				ribbon.lineTo(lineEnd - bevel, rowTop);
				ribbon.lineTo(lineEnd, rowBottom);
				// 第二行带下缘往回 → 外角（与折行左缘相交）
				ribbon.lineTo(footLeft + bh + fr, rowBottom);
				ribbon.quadTo(footLeft + bh, rowBottom, footLeft + bh - fr * HALF_SQRT_2, rowBottom - fr * HALF_SQRT_2);
				ribbon.closePath();
				forkTopX[forkIndex] = forkX;
				// 支线行的站圆与主线一样大，斜槽也就一样大
				final float branchRadius = bh * PLAIN_DIAMETER_BAND_RATIO / 2F;
				// 支线车站排在第二行带上：左端躲开折行斜带、右端留出缺口与端头斜切的安全距离
				final float firstX = Math.max(hMargin + margin, footLeft + bh * BRANCH_FIRST_AFTER_FOOT_BH);
				final float lastX = Math.max(firstX, lineEnd - safeRight - bh * branchTransferSpace);
				final float[] x = new float[count];
				for (int j = 0; j < count; j++) {
					x[j] = count > 1 ? firstX + (lastX - firstX) * j / (count - 1F) : (firstX + lastX) / 2F;
				}
				layouts.add(new BranchLayout(branchStations, rowCy, ribbon, x,
						branch.forkIndex() < currentIndex ? greyAwt : new Color(branch.lineColor() | 0xFF000000, true),
						forkX, branchHalf, branchRadius));
			}

			final Path2D band = bandPath(hMargin, lineEnd, bandCy, bh, 0F, bevel);
			fillMirrored(g, band, lineAwt, reverse, w);

			final float notchW = bh * NOTCH_WIDTH_RATIO;
			final float notchDepth = bh * NOTCH_DEPTH_RATIO;

			if (currentIndex > 0) {
				final float forkLeft = cx[currentIndex] - branchHalfOf(bh);
				// 灰带一直铺到徽盘底下（设计原图里灰带是从徽盘底下穿过去的），
				// 换色缝整段藏在徽盘里，露在外面的断口由下面的白当剪成弧形
				final float greyEnd = forkTopX[currentIndex] != 0F ? Math.min(lineEnd, forkLeft + bh) : cx[currentIndex] + currentR;
				fillMirrored(g, bandPath(hMargin, greyEnd, bandCy, bh, 0F, 0F), greyAwt, reverse, w);
			}

			// 徽周白当：色带在徽盘外让开 5.1mm（设计原图徽盘四周一圈白当，红带灰带都在白当处断开）。
			// 必须在两条色带都画完之后再剪，否则后画的灰带会把白当盖掉。
			g.setComposite(AlphaComposite.DstOut);
			g.setColor(Color.WHITE);
			final float moatCx = fx(cx[currentIndex], reverse, w);
			g.fill(new Ellipse2D.Float(moatCx - currentMoatR, currentCy - currentMoatR, currentMoatR * 2F, currentMoatR * 2F));
			g.setComposite(AlphaComposite.SrcOver);

			final Shape bandClip = g.getClip();
			final float outlineW = Math.max(1.5F, bh * STUB_OUTLINE_RATIO) * 2F;
			g.clip(reverse ? mirror(band, w) : band);
			g.setComposite(AlphaComposite.DstOut);
			g.setColor(Color.WHITE);
			g.setStroke(new BasicStroke(outlineW, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
			for (final BranchLayout layout : layouts) {
				for (final float edgeX : new float[]{layout.forkTopX() - layout.halfW(), layout.forkTopX() + layout.halfW()}) {
					// 白缝跟折行斜带同向（左上 → 右下）：横向每一行右移 1
					g.draw(new Line2D.Float(fx(edgeX, reverse, w), bandTop, fx(edgeX + bh, reverse, w), bandBottom));
				}
			}
			g.setClip(bandClip);
			g.setComposite(AlphaComposite.SrcOver);
			for (final BranchLayout layout : layouts) {
				fillMirrored(g, layout.ribbon(), layout.colour(), reverse, w);
			}

			final Shape oldClip = g.getClip();
			g.setComposite(AlphaComposite.DstOut);
			g.setColor(Color.WHITE);
			g.clip(reverse ? mirror(band, w) : band);
			for (int i = 0; i < stationCount; i++) {
				if (!data.stations().get(i).interchanges().isEmpty()) continue;
				drawNotch(g, slotCx[i] - notchW / 2F, bandTop, notchDepth, notchW, reverse, w);
			}
			g.setClip(oldClip);
			for (final BranchLayout layout : layouts) {
				g.clip(reverse ? mirror(layout.ribbon(), w) : layout.ribbon());
				for (int j = 0; j < layout.x().length; j++) {
					if (!layout.stations().get(j).interchanges().isEmpty()) continue;
					drawNotch(g, layout.x()[j] + bh * CIRCLE_ABOVE_RATIO - notchW / 2F, layout.cy() - bh / 2F,
							notchDepth, notchW, reverse, w);
				}
				g.setClip(oldClip);
			}

			// 车站圆
			final Font nodeFont = numberFont.deriveFont(Font.PLAIN, Math.max(1F, CRTFasciaLayout.ptToMm(NORMAL_NUMBER_PT) * bh / CRTFasciaLayout.ARROW_HEIGHT_MM));
			// 当站徽里的线路号与站号用粗体：设计原图笔画/字高 0.143，常规字重只有 0.077，明显偏细
			final float currentFontSize = Math.max(1F, Math.min(CRTFasciaLayout.ptToMm(CURRENT_NUMBER_PT), currentR * NODE_FONT_RADIUS_RATIO));
			final Font currentNodeFont = numberFont.deriveFont(Font.BOLD, currentFontSize);
			final Font currentNodeTextFont = nameFont.deriveFont(Font.BOLD, currentFontSize);
			for (int i = 0; i < stationCount; i++) {
				if (i == currentIndex) {
					// 当站徽留到最后画：压在换乘斜带之上，斜带从徽盘下缘探出
					continue;
				}
				// 已经过的车站圆环与站号同样用中性灰
				drawNode(g, fx(cx[i], reverse, w), circleCy, circleR, ringW, i < currentIndex ? greyAwt : lineAwt,
						data.stations().get(i).number(), pickFont(data.stations().get(i).number(), nodeFont, nameFont));
			}
			// 支线车站圆与主线同款：白底圆 + 支线色环 + 支线站号，压在第二行线带的上缘
			for (final BranchLayout layout : layouts) {
				final float rowCircleCy = layout.cy() - bh / 2F - bh * CIRCLE_ABOVE_RATIO;
				for (int j = 0; j < layout.x().length; j++) {
					final LineMapData.Station station = layout.stations().get(j);
					drawNode(g, fx(layout.x()[j], reverse, w), rowCircleCy, circleR, ringW, layout.colour(),
							station.number(), pickFont(station.number(), nodeFont, nameFont));
				}
			}

			// 站名
			final float[] bandPitch = new float[1 + layouts.size()];
			bandPitch[0] = pitch;
			final List<NameSlot> slots = new ArrayList<>();
			final float topLimit = bh * EDGE_MARGIN_RATIO;
			for (int i = 0; i < stationCount; i++) {
				// 锚点 = 本站圆沿那条 45° 线往「远离线带」一侧退到圆外一点
				final float r = i == currentIndex ? currentR : circleR;
				// 锚点按徽心算，站名才不会压到圆上
				final float cy = i == currentIndex ? currentCy : circleCy;
				final float off = (r + bh * NAME_ANCHOR_GAP_RATIO) * HALF_SQRT_2;
				slots.add(new NameSlot(data.stations().get(i), cx[i] - off, cy - off, false,
						i == currentIndex, 0, i == currentIndex ? lineAwt : textAwt, topLimit));
			}
			// 支线站名挤在两行线带之间：下界是主线带的换乘圆徽区，不许压上去
			final float branchLimit = bandBottom + bh * (stubDepthRatio + BADGE_RADIUS_RATIO + 0.25F);
			for (int k = 0; k < layouts.size(); k++) {
				final BranchLayout layout = layouts.get(k);
				final float rowCircleCy = layout.cy() - bh / 2F - bh * CIRCLE_ABOVE_RATIO;
				final float off = (circleR + bh * NAME_ANCHOR_GAP_RATIO) * HALF_SQRT_2;
				bandPitch[k + 1] = layout.x().length > 1
						? (layout.x()[layout.x().length - 1] - layout.x()[0]) / (layout.x().length - 1F) : Float.MAX_VALUE;
				for (int j = 0; j < layout.x().length; j++) {
					slots.add(new NameSlot(layout.stations().get(j), layout.x()[j] - off, rowCircleCy - off, false, false,
							k + 1, textAwt, branchLimit));
				}
			}
			drawStationNames(g, slots, h, w, bandPitch, bh, nameFont, numberFont, reverse);

			if (hasTransfers(data.stations()) || branchTransfers) {
				// 单独镂空圆徽文字，避免擦掉下层线路与站名。
				final BufferedImage transferLayer = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
				final Graphics2D transferGraphics = transferLayer.createGraphics();
				try {
					transferGraphics.setRenderingHints(g.getRenderingHints());
					// 换乘斜带：普通站从带上缘那条 45° 线起笔；当站从徽盘边缘起笔，整条斜带压在色带之上
					final float[] startX = slotCx.clone();
					final float[] startY = new float[stationCount];
					for (int i = 0; i < stationCount; i++) {
						startY[i] = bandTop;
						if (i == currentIndex) {
							startX[i] = cx[currentIndex] + currentR * HALF_SQRT_2;
							startY[i] = currentCy + currentR * HALF_SQRT_2;
						}
					}
					drawTransferRow(transferGraphics, data.stations(), startX, startY,
							bandTop + bh * TRANSFER_CIRCLE_DROP_RATIO, bh, w, reverse, nameFont, numberFont, textAwt);
					for (final BranchLayout layout : layouts) {
						final float[] slotsX = layout.x().clone();
						final float[] slotsY = new float[slotsX.length];
						for (int j = 0; j < slotsX.length; j++) {
							slotsX[j] += bh * CIRCLE_ABOVE_RATIO;
							slotsY[j] = layout.cy() - bh / 2F;
						}
						drawTransferRow(transferGraphics, layout.stations(), slotsX, slotsY,
								layout.cy() - bh / 2F + bh * (1F + BRANCH_STUB_DEPTH_RATIO) + bh * BADGE_RADIUS_RATIO,
								bh, w, reverse, nameFont, numberFont, textAwt);
					}
					// 徽周白当同样剪在换乘斜带上：斜带从白当外缘探出，与徽盘之间留一圈白当（设计原图如此）
					transferGraphics.setComposite(AlphaComposite.DstOut);
					transferGraphics.setColor(Color.WHITE);
					final Shape moatHole = new Ellipse2D.Float(cx[currentIndex] - currentMoatR, currentCy - currentMoatR,
							currentMoatR * 2F, currentMoatR * 2F);
					transferGraphics.fill(reverse ? mirror(moatHole, w) : moatHole);
					transferGraphics.setComposite(AlphaComposite.SrcOver);
				} finally {
					transferGraphics.dispose();
				}
				g.drawImage(transferLayer, 0, 0, null);
			}

			// 当站徽：不铺白底环，圆盘直接压在吊板贴图上；画在最后，压住换乘斜带的起点
			RoundMapDrawingInverse.draw(g, Math.round(fx(cx[currentIndex], reverse, w)), Math.round(currentCy),
					Math.round(currentR), Math.max(1, Math.round(ringW)), lineAwt, lineAwt,
					currentNodeFont, currentNodeTextFont,
					MtrData.cleanRouteNumber(data.lineNumber()), data.stations().get(currentIndex).number(), true);

			g.dispose();
			return CRTFasciaLayout.fitPanel(img, groupBlocks, bandHeight, baseHeight);
		} catch (Exception e) {
			LOGGER.error("Failed to render fascia line map ({} stations)", data == null ? 0 : data.stations().size(), e);
			return null;
		}
	}

	private static final class BranchLayout {

		private final List<LineMapData.Station> stations;
		private final float cy;
		private final Shape ribbon;
		private final float[] x;
		private final Color colour;
		private final float forkTopX;
		private final float halfW;
		private final float circleR;

		private BranchLayout(List<LineMapData.Station> stations, float cy, Shape ribbon, float[] x, Color colour,
				float forkTopX, float halfW, float circleR) {
			this.stations = stations;
			this.cy = cy;
			this.ribbon = ribbon;
			this.x = x;
			this.colour = colour;
			this.forkTopX = forkTopX;
			this.halfW = halfW;
			this.circleR = circleR;
		}

		private List<LineMapData.Station> stations() {
			return stations;
		}

		private float cy() {
			return cy;
		}

		private Shape ribbon() {
			return ribbon;
		}

		private float[] x() {
			return x;
		}

		private Color colour() {
			return colour;
		}

		private float forkTopX() {
			return forkTopX;
		}

		private float halfW() {
			return halfW;
		}

		private float circleR() {
			return circleR;
		}
	}

	/**
	 * 环线线路图：首尾相接，画成两端半圆的胶囊轮廓。上行走左→右、下行回右→左，两端半圆接上；
	 * 车站圆在胶囊外侧（上行在上、下行在下），站名继续沿那条 45° 轴往外铺，换乘圆徽放进胶囊内部的空白。
	 * 环线没有「已经过的车站」这种方向感，整条线只用一种颜色，本站用大一号的反白圆徽标出；
	 * 支线在环线上不画（胶囊里没有第二条带可以接出去）。
	 */
	private static void drawLoop(Graphics2D g, LineMapData data, int w, int h, Color lineAwt, Color textAwt,
			Font nameFont, Font numberFont, boolean reverse) {
		final int stationCount = data.stations().size();
		final int currentIndex = Math.max(0, Math.min(stationCount - 1, data.currentIndex()));
		final int topCount = (stationCount + 1) / 2;
		final int bottomCount = stationCount - topCount;
		final int columns = Math.max(1, Math.max(topCount, bottomCount));

		final float hMargin = CRTFasciaLayout.ARROW_SIDE_MM;
		float bh = h * LOOP_BAND_RATIO;
		float gap = h * LOOP_GAP_RATIO;
		float capR = (gap + bh) / 2F;
		float pitch = 1F;
		for (int pass = 0; pass < 4; pass++) {
			final float xLeft = hMargin + capR;
			final float xRight = w - hMargin - capR;
			final float usable = Math.max(1F, xRight - xLeft - 2F * bh * LOOP_END_INSET_BH);
			pitch = columns > 1 ? usable / (columns - 1F) : usable;
			bh = Math.min(bh, pitch * PLAIN_DIAMETER_PITCH_RATIO / PLAIN_DIAMETER_BAND_RATIO);
			// 胶囊上下各留一条站名位，中间的空档至少要够放一排换乘圆徽
			gap = Math.max(bh * LOOP_MIN_GAP_BH, Math.min(h * LOOP_GAP_RATIO, h - bh - 2F * bh * LOOP_NAME_SPACE_BH));
			capR = (gap + bh) / 2F;
		}
		final float xLeft = hMargin + capR;
		final float xRight = w - hMargin - capR;
		final float usable = Math.max(1F, xRight - xLeft - 2F * bh * LOOP_END_INSET_BH);
		pitch = columns > 1 ? usable / (columns - 1F) : 1F;
		bh = Math.min(bh, pitch * PLAIN_DIAMETER_PITCH_RATIO / PLAIN_DIAMETER_BAND_RATIO);

		final float mid = h / 2F;
		final float bandTopCy = mid - gap / 2F;
		final float bandBotCy = mid + gap / 2F;
		final float bandTopEdge = bandTopCy - bh / 2F;
		final float bandBotEdge = bandBotCy + bh / 2F;
		final float innerTop = bandTopCy + bh / 2F;
		final float innerBottom = bandBotCy - bh / 2F;
		final float circleR = bh * PLAIN_DIAMETER_BAND_RATIO / 2F;
		final float ringW = Math.max(1F, bh * RING_RATIO);
		final float nodeTopCy = bandTopEdge - bh * CIRCLE_ABOVE_RATIO;
		final float nodeBotCy = bandBotEdge + bh * CIRCLE_ABOVE_RATIO;
		final float notchW = bh * NOTCH_WIDTH_RATIO;
		final float notchDepth = bh * NOTCH_DEPTH_RATIO;

		// 胶囊 = 外圆角矩形 - 内圆角矩形（两端取整圆，就是胶囊轮廓）
		final float outerTop = bandTopEdge;
		final float outerHeight = Math.max(2F, bandBotEdge - outerTop);
		final float outerWidth = Math.max(outerHeight, (xRight + capR) - hMargin);
		final float innerHeight = Math.max(1F, outerHeight - 2F * bh);
		final Area ring = new Area(new RoundRectangle2D.Float(hMargin, outerTop, outerWidth, outerHeight, outerHeight, outerHeight));
		ring.subtract(new Area(new RoundRectangle2D.Float(hMargin + bh, outerTop + bh, Math.max(1F, outerWidth - 2F * bh),
				innerHeight, innerHeight, innerHeight)));
		fillMirrored(g, ring, lineAwt, reverse, w);

		// 上行左→右，下行右→左；下行站少时居中，两行用同一个站距
		final float xStartTop = xLeft + bh * LOOP_END_INSET_BH;
		final float xStartBottom = xStartTop + (columns - bottomCount) * pitch / 2F;
		final float[] stationX = new float[stationCount];
		for (int i = 0; i < topCount; i++) {
			stationX[i] = xStartTop + i * pitch;
		}
		for (int j = 0; j < bottomCount; j++) {
			stationX[topCount + j] = xStartBottom + (bottomCount - 1 - j) * pitch;
		}

		// 本站圆比普通站圆大：先沿 45° 轴往线带方向靠，再退到与线带外缘相切
		final boolean currentTop = currentIndex < topCount;
		final float currentR = circleR * CURRENT_DIAMETER_RATIO;
		final float currentAxisCy = currentTop
				? nodeTopCy + (currentR - circleR)
				: nodeBotCy - (currentR - circleR);
		final float currentShift = currentTop
				? Math.max(0F, currentAxisCy + currentR - bandTopEdge)
				: Math.max(0F, bandBotEdge - (currentAxisCy - currentR));
		final float currentCy = currentTop ? currentAxisCy - currentShift : currentAxisCy + currentShift;
		final float currentX = stationX[currentIndex] + (currentTop ? -currentShift : currentShift);

		// 斜槽：上行从带上缘往下切，下行从带下缘往上切，斜向始终是「左上 → 右下」
		final Shape oldClip = g.getClip();
		g.clip(reverse ? mirror(ring, w) : ring);
		g.setComposite(AlphaComposite.DstOut);
		g.setColor(Color.WHITE);
		for (int i = 0; i < stationCount; i++) {
			final boolean top = i < topCount;
			final float centreY = i == currentIndex ? currentAxisCy : (top ? nodeTopCy : nodeBotCy);
			final float slotX = stationX[i] + ((top ? bandTopEdge : bandBotEdge) - centreY);
			if (top) {
				drawNotch(g, slotX - notchW / 2F, bandTopEdge, notchDepth, notchW, reverse, w);
			} else {
				drawNotchUp(g, slotX - notchW / 2F, bandBotEdge, notchDepth, notchW, reverse, w);
			}
		}
		g.setClip(oldClip);

		g.setComposite(AlphaComposite.SrcOver);

		// 车站圆
		final Font nodeFont = numberFont.deriveFont(Font.PLAIN, Math.max(1F, CRTFasciaLayout.ptToMm(NORMAL_NUMBER_PT) * bh / CRTFasciaLayout.ARROW_HEIGHT_MM));
		// 当站徽里的线路号与站号用粗体（设计原图笔画/字高 0.143，常规字重偏细）
		final float currentFontSize = Math.max(1F, Math.min(CRTFasciaLayout.ptToMm(CURRENT_NUMBER_PT), currentR * NODE_FONT_RADIUS_RATIO));
		final Font currentNodeFont = numberFont.deriveFont(Font.BOLD, currentFontSize);
		final Font currentNodeTextFont = nameFont.deriveFont(Font.BOLD, currentFontSize);
		for (int i = 0; i < stationCount; i++) {
			final boolean top = i < topCount;
			final float x = fx(i == currentIndex ? currentX : stationX[i], reverse, w);
			if (i == currentIndex) {
				RoundMapDrawingInverse.draw(g, Math.round(x), Math.round(currentCy), Math.round(currentR),
						Math.max(1, Math.round(ringW)), lineAwt, lineAwt, currentNodeFont, currentNodeTextFont,
						MtrData.cleanRouteNumber(data.lineNumber()), data.stations().get(i).number(), true);
			} else {
				drawNode(g, x, top ? nodeTopCy : nodeBotCy, circleR, ringW, lineAwt, data.stations().get(i).number(),
						pickFont(data.stations().get(i).number(), nodeFont, nameFont));
			}
		}

		// 站名：上行沿 45° 轴往左上铺，下行往右下铺，都在胶囊外侧
		final float topLimit = bh * EDGE_MARGIN_RATIO;
		final List<NameSlot> slots = new ArrayList<>();
		for (int i = 0; i < stationCount; i++) {
			final boolean top = i < topCount;
			final float r = i == currentIndex ? currentR : circleR;
			final float shift = i == currentIndex ? currentShift : 0F;
			final float cy = i == currentIndex ? currentCy : (top ? nodeTopCy : nodeBotCy);
			final float off = (r + bh * NAME_ANCHOR_GAP_RATIO) * HALF_SQRT_2;
			final float x = stationX[i] + (top ? -shift : shift);
			slots.add(new NameSlot(data.stations().get(i), x + (top ? -off : off), cy + (top ? -off : off), !top,
					i == currentIndex, top ? 0 : 1, i == currentIndex ? lineAwt : textAwt, top ? topLimit : 0F));
		}
		drawStationNames(g, slots, h, w, new float[]{pitch, pitch}, bh, nameFont, numberFont, reverse);

		if (data.stations().stream().anyMatch(station -> !station.interchanges().isEmpty())) {
			// 单独镂空圆徽文字，避免擦掉下层线路与站名。
			final BufferedImage transferLayer = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
			final Graphics2D transferGraphics = transferLayer.createGraphics();
			try {
				transferGraphics.setRenderingHints(g.getRenderingHints());
				// 换乘圆徽放在胶囊内部的空白处，贴着各自那一行线带
				final float innerH = Math.max(1F, innerBottom - innerTop);
				final float badgeR = Math.min(bh * BADGE_RADIUS_RATIO, innerH * 0.24F);
				final float badgeGap = bh * 0.06F;
				final float badgeFontSize = Math.max(4F, Math.min(bh * BADGE_FONT_RATIO, badgeR * 1.15F));
				for (int i = 0; i < stationCount; i++) {
					final List<LineMapData.Interchange> interchanges = data.stations().get(i).interchanges();
					if (interchanges.isEmpty()) {
						continue;
					}
					final int count = Math.min(MAX_INTERCHANGE_STUBS, interchanges.size());
					final float totalW = count * badgeR * 2F + (count - 1) * badgeGap;
					final float firstX = stationX[i] - totalW / 2F + badgeR;
					final float cy = i < topCount ? innerTop + innerH * 0.06F + badgeR : innerBottom - innerH * 0.06F - badgeR;
					for (int k = 0; k < count; k++) {
						final LineMapData.Interchange interchange = interchanges.get(k);
						final float badgeX = fx(firstX + k * (badgeR * 2F + badgeGap), reverse, w);
						transferGraphics.setColor(new Color(interchange.color() | 0xFF000000, true));
						transferGraphics.fill(new Ellipse2D.Float(badgeX - badgeR, cy - badgeR, badgeR * 2F, badgeR * 2F));
						drawCentredText(transferGraphics, interchange.number(), badgeX, cy,
								pickFont(interchange.number(), numberFont, nameFont).deriveFont(Font.PLAIN, badgeFontSize), Color.WHITE);
					}
				}
			} finally {
				transferGraphics.dispose();
			}
			g.drawImage(transferLayer, 0, 0, null);
		}
	}

	private static final class NameSlot {

		private final LineMapData.Station station;
		private final float x;
		private final float anchorY;
		private final boolean below;
		private final boolean current;
		private final int band;
		private final Color colour;
		private final float limitY;

		private NameSlot(LineMapData.Station station, float x, float anchorY, boolean below, boolean current, int band,
				Color colour, float limitY) {
			this.station = station;
			this.x = x;
			this.anchorY = anchorY;
			this.below = below;
			this.current = current;
			this.band = band;
			this.colour = colour;
			this.limitY = limitY;
		}

		private LineMapData.Station station() {
			return station;
		}

		private float x() {
			return x;
		}

		private float anchorY() {
			return anchorY;
		}

		private boolean below() {
			return below;
		}

		private boolean current() {
			return current;
		}

		private int band() {
			return band;
		}

		private Color colour() {
			return colour;
		}

		private float limitY() {
			return limitY;
		}
	}

	private static float lineEndOf(int w, float hMargin, float greyW) {
		return Math.max(1F, w - hMargin - greyW);
	}

	private static float pitchOf(float lineEnd, float hMargin, float leftMargin, float rightMargin, int stationCount) {
		// 首末站都内缩同样的留白：末站的斜切槽才不会被线带端头切掉
		final float usable = Math.max(1F, lineEnd - hMargin - leftMargin - rightMargin);
		return stationCount > 1 ? usable / (stationCount - 1) : usable;
	}

	private static float rightStubInset(float bh, float margin, float stubDepthRatio, LineMapData data) {
		if (data.stations().isEmpty()) {
			return 0F;
		}
		final int last = data.stations().size() - 1;
		float inset = 0F;
		if (!data.stations().get(last).interchanges().isEmpty()) {
			final float drift = bh * (1F + stubDepthRatio - STUB_START_RATIO) * STUB_SLOPE;
			final float groupHalf = stubGroupHalfOf(bh, Float.MAX_VALUE, data.stations().get(last).interchanges().size());
			inset = Math.max(0F, bh * STUB_TOP_OFFSET_RATIO + groupHalf + drift
					+ bh * BADGE_RADIUS_RATIO - margin);
		}
		// 末站就是当站时，徽盘（连白缝）也要整个留在板内
		if (last == data.currentIndex()) {
			final float badgeClear = bh * PLAIN_DIAMETER_BAND_RATIO / 2F * CURRENT_DIAMETER_RATIO
					+ bh * BADGE_MOAT_RATIO + bh * EDGE_SAFE_RATIO - margin;
			inset = Math.max(inset, badgeClear);
		}
		return Math.max(0F, inset);
	}


	private static float leftNotchInset(float bh, float margin, LineMapData data, int currentIndex, boolean forkAtFirst) {
		if (data.stations().isEmpty()) {
			return 0F;
		}
		final int stubCount = Math.min(MAX_INTERCHANGE_STUBS, data.stations().get(0).interchanges().size());
		final float notchW = bh * NOTCH_WIDTH_RATIO;
		// 槽左缘相对首站中心的距离（带正负号），整条槽都要离线带左端头留出安全距离
		final float notchLeft;
		if (forkAtFirst) {
			notchLeft = -branchHalfOf(bh) - notchW;
		} else if (stubCount > 0) {

			// 换乘斜带的整组左缘 = 槽心 - 组半宽 - 斜带半宽（比槽本身还靠左）
			notchLeft = bh * STUB_TOP_OFFSET_RATIO - stubGroupHalfOf(bh, Float.MAX_VALUE, stubCount)
					- stubHalfOf(bh);
		} else if (currentIndex == 0) {
			// 当站斜槽落在徽心那条 45° 线上：徽心比普通站圆心低，交点比普通站更靠右
			notchLeft = bh * (CIRCLE_ABOVE_RATIO - CURRENT_DROP_RATIO) - notchW / 2F;
		} else {
			notchLeft = bh * (CIRCLE_ABOVE_RATIO - NOTCH_WIDTH_RATIO / 2F);
		}
		// 尾端是竖直矩形收尾，最左的点就是 hMargin，不需要再额外让出端头斜切的投影
		float inset = Math.max(0F, -notchLeft + bh * EDGE_SAFE_RATIO - margin);
		// 首站就是当站时，徽盘（连白缝）也要整个留在板内
		if (currentIndex == 0) {
			final float badgeClear = bh * PLAIN_DIAMETER_BAND_RATIO / 2F * CURRENT_DIAMETER_RATIO
					+ bh * BADGE_MOAT_RATIO + bh * EDGE_SAFE_RATIO - margin;
			inset = Math.max(inset, badgeClear);
		}
		return Math.max(0F, inset);
	}

	// 是否有支线从首站分叉出去
	private static boolean forkAtFirst(List<LineMapData.Branch> branches) {
		for (final LineMapData.Branch branch : branches) {
			if (branch.forkIndex() <= 0 && (!branch.afterStations().isEmpty() || !branch.beforeStations().isEmpty())) {
				return true;
			}
		}
		return false;
	}

	private static float stubHalfOf(float bh) {
		return Math.max(1F, bh * STUB_LINE_RATIO) * HALF_SQRT_2;
	}

	private static float branchHalfOf(float bh) {
		return Math.max(1F, bh * BRANCH_LINE_RATIO) * HALF_SQRT_2;
	}

	private static void roundCorner(Area area, float px, float py, float bx, float by, float r) {
		final float d = (float) (r / Math.sin(Math.toRadians(67.5)));
		area.subtract(new Area(new Ellipse2D.Float(px + bx * d - r, py + by * d - r, r * 2F, r * 2F)));
	}

	private static float stubGroupHalfOf(float bh, float pitch, int interchangeCount) {
		final int count = Math.min(MAX_INTERCHANGE_STUBS, interchangeCount);
		if (count <= 1) {
			return 0F;
		}
		final float gapW = bh * 0.06F;
		final float groupR = Math.min(bh * BADGE_RADIUS_RATIO, Math.max(bh * 0.12F, (pitch - gapW) / (count * 2F)));
		return (count - 1) / 2F * (groupR * 2F + gapW);
	}

	private static boolean hasTransfers(List<LineMapData.Station> stations) {
		return stations.stream().anyMatch(station -> !station.interchanges().isEmpty());
	}

	private static void drawTransferRow(Graphics2D g, List<LineMapData.Station> stations, float[] startX, float[] startY,
			float circleY, float bh, int w, boolean reverse, Font nameFont, Font numberFont, Color text) {
		Shape transferLabel = CRTFasciaType.TRANSFER.label(g, TRANSFER_LABEL + "|" + TRANSFER_LATIN,
				nameFont, numberFont, reverse ? 1 : -1, Double.POSITIVE_INFINITY, false);
		final AffineTransform labelTransform = AffineTransform.getRotateInstance(reverse ? -CRTFasciaLayout.LABEL_ANGLE : CRTFasciaLayout.LABEL_ANGLE);
		labelTransform.scale(bh / CRTFasciaLayout.ARROW_HEIGHT_MM, bh / CRTFasciaLayout.ARROW_HEIGHT_MM);
		labelTransform.translate(0, -transferLabel.getBounds2D().getMinY());
		transferLabel = labelTransform.createTransformedShape(transferLabel);
		final float r = bh * BADGE_RADIUS_RATIO;
		final float gap = bh * 0.06F;
		final float step = (2F * r + gap) * HALF_SQRT_2;
		final float fontSize = Math.max(4F, Math.min(bh * BADGE_FONT_RATIO, r * 1.15F));
		for (int i = 0; i < stations.size(); i++) {
			final List<LineMapData.Interchange> transfers = stations.get(i).interchanges();
			if (transfers.isEmpty()) continue;
			final int count = Math.min(MAX_INTERCHANGE_STUBS, transfers.size());
			// 斜带始终 45°：从起笔点斜下，所有换乘圆心落在同一条水平线上
			final float dx = circleY - startY[i];
			final float endX = startX[i] + dx;
			g.setColor(new Color(transfers.get(0).color() | 0xFF000000, true));
			fillStub(g, startX[i], startY[i], endX, circleY, stubHalfOf(bh), reverse, w);
			for (int j = 0; j < count; j++) {
				final LineMapData.Interchange transfer = transfers.get(j);
				final float cx = fx(endX + j * step, reverse, w);
				final float cy = circleY + j * step;
				g.setColor(new Color(transfer.color() | 0xFF000000, true));
				g.fill(new Ellipse2D.Float(cx - r, cy - r, 2F * r, 2F * r));
				knockOutTransferNumber(g, transfer.number(), cx, cy,
						pickFont(transfer.number(), numberFont, nameFont).deriveFont(Font.PLAIN, fontSize), r);
			}
			final float d = (count - 1) * step + (r + gap) * HALF_SQRT_2;
			g.setColor(text);
			g.fill(AffineTransform.getTranslateInstance(fx(endX + d, reverse, w), circleY + d).createTransformedShape(transferLabel));
		}
	}

	private static void knockOutTransferNumber(Graphics2D g, String text, float x, float y, Font font, float r) {
		if (text == null || text.isEmpty()) return;
		final TextLayout layout = new TextLayout(text, font, g.getFontRenderContext());
		final Rectangle2D ink = layout.getBounds();
		final double scale = Math.min(1D, r * 1.55D / Math.max(1D, ink.getWidth()));
		final AffineTransform tx = AffineTransform.getTranslateInstance(x, y);
		tx.scale(scale, scale);
		tx.translate(-ink.getCenterX(), -ink.getCenterY());
		final Composite old = g.getComposite();
		g.setComposite(AlphaComposite.DstOut);
		g.fill(layout.getOutline(tx));
		g.setComposite(old);
	}

	private static void fillStub(Graphics2D g, float startX, float startY, float endX, float endY, float halfW,
			boolean reverse, int w) {
		final Path2D stub = new Path2D.Float();
		stub.moveTo(startX - halfW, startY);
		stub.lineTo(startX + halfW, startY);
		stub.lineTo(endX + halfW, endY);
		stub.lineTo(endX - halfW, endY);
		stub.closePath();
		fillMirrored(g, stub, null, reverse, w);
	}

	private static float rowSpaceOf(int h, float bh) {
		return Math.max(bh, h - bh * (2F * EDGE_MARGIN_RATIO + NAME_STRIP_BH + BAND_TO_NAME_BH + 0.5F));
	}

	private static float leftBranchInset(float bh, float margin, float rowPitch, float pitch, List<LineMapData.Branch> branches) {
		if (branches.isEmpty()) {
			return 0F;
		}
		int deepestRow = 1;
		int leftmostFork = Integer.MAX_VALUE;
		for (int k = 0; k < branches.size(); k++) {
			deepestRow = Math.max(deepestRow, k + 1);
			leftmostFork = Math.min(leftmostFork, Math.max(0, branches.get(k).forkIndex()));
		}
		// 折行斜带从分叉站中心穿过主线带
		final float run = deepestRow * rowPitch + bh * (EDGE_SAFE_RATIO + BRANCH_LINE_RATIO) * HALF_SQRT_2;
		return Math.max(0F, run - margin - leftmostFork * pitch);
	}

	private static float clamp(float value, float min, float max) {
		return value < min ? min : Math.min(value, max);
	}

	private static Path2D bandPath(float x1, float x2, float cy, float height, float leftBevel, float rightBevel) {
		final float top = cy - height / 2F;
		final float bottom = cy + height / 2F;
		final Path2D path = new Path2D.Float();
		path.moveTo(x1, top);
		path.lineTo(x2 - rightBevel, top);
		path.lineTo(x2, bottom);
		path.lineTo(x1 + leftBevel, bottom);
		path.closePath();
		return path;
	}

	private static List<LineMapData.Station> reversed(List<LineMapData.Station> stations) {
		final List<LineMapData.Station> reversed = new ArrayList<>(stations);
		java.util.Collections.reverse(reversed);
		return reversed;
	}

	private static float fx(float x, boolean reverse, int w) {
		return reverse ? w - x : x;
	}

	private static Shape mirror(Shape shape, int w) {
		return AffineTransform.getTranslateInstance(w, 0).createTransformedShape(
				AffineTransform.getScaleInstance(-1, 1).createTransformedShape(shape));
	}

	private static void fillMirrored(Graphics2D g, Shape shape, Color color, boolean reverse, int w) {
		if (color != null) {
			g.setColor(color);
		}
		g.fill(reverse ? mirror(shape, w) : shape);
	}

	private static void drawNotch(Graphics2D g, float leftX, float edgeY, float height, float width, boolean reverse, int w) {
		final Path2D notch = new Path2D.Float();
		notch.moveTo(leftX, edgeY - 1F);
		notch.lineTo(leftX + width, edgeY - 1F);
		notch.lineTo(leftX + width + height, edgeY + height);
		notch.lineTo(leftX + height, edgeY + height);
		notch.closePath();
		fillMirrored(g, notch, null, reverse, w);
	}

	/** 从线带下缘往带内切的斜槽（环线下行那一行用），斜向仍是「左上 → 右下」。 */
	private static void drawNotchUp(Graphics2D g, float leftX, float edgeY, float height, float width, boolean reverse, int w) {
		final Path2D notch = new Path2D.Float();
		notch.moveTo(leftX, edgeY + 1F);
		notch.lineTo(leftX + width, edgeY + 1F);
		notch.lineTo(leftX + width - height, edgeY - height);
		notch.lineTo(leftX - height, edgeY - height);
		notch.closePath();
		fillMirrored(g, notch, null, reverse, w);
	}

	private static void drawNode(Graphics2D g, float x, float y, float r, float ringW, Color lineAwt,
			String number, Font font) {
		final float fillR = Math.max(1F, r - ringW);
		g.setComposite(AlphaComposite.DstOut);
		g.setColor(Color.WHITE);
		g.fill(new Ellipse2D.Float(x - fillR, y - fillR, fillR * 2F, fillR * 2F));
		g.setComposite(AlphaComposite.SrcOver);
		g.setColor(lineAwt);
		g.setStroke(new BasicStroke(ringW));
		final float strokeR = r - ringW / 2F;
		g.draw(new Ellipse2D.Float(x - strokeR, y - strokeR, strokeR * 2F, strokeR * 2F));
		drawCentredText(g, number, x, y, font, lineAwt);
	}

	private static Font pickFont(String text, Font numberFont, Font textFont) {
		return text != null && FontRenderUtils.isNumeric(text) ? numberFont : textFont;
	}

	private static void drawStationNames(Graphics2D g, List<NameSlot> slots, int h, int w,
			float[] bandPitch, float bh, Font nameFont, Font latinFont, boolean reverse) {
		final Shape[] labels = new Shape[slots.size()];
		final double angle = reverse ? -CRTFasciaLayout.STATION_NAME_ANGLE : CRTFasciaLayout.STATION_NAME_ANGLE;

		// 先按最长/最高的站名求一个统一缩放，保证一排站名同样大小
		float nameScale = 1F;
		for (int i = 0; i < slots.size(); i++) {
			final NameSlot slot = slots.get(i);
			final CRTFasciaType type = slot.current() ? CRTFasciaType.MAP_CURRENT : CRTFasciaType.MAP_NORMAL;
			Shape label = type.label(g, slot.station().name(), nameFont, latinFont, slot.below() != reverse ? -1 : 1,
					Double.POSITIVE_INFINITY, true);
			if (slot.below()) label = AffineTransform.getTranslateInstance(0, -label.getBounds2D().getMinY()).createTransformedShape(label);
			labels[i] = AffineTransform.getRotateInstance(angle).createTransformedShape(label);
			final Rectangle2D bounds = labels[i].getBounds2D();
			if (bounds.isEmpty()) continue;
			final float x = fx(slot.x(), reverse, w);
			final float y = slot.anchorY();
			final float top = slot.below() ? NAME_EDGE_PADDING : Math.max(NAME_EDGE_PADDING, slot.limitY());
			final float bottom = h - (slot.below() ? bh * EDGE_MARGIN_RATIO : NAME_EDGE_PADDING);
			nameScale = fitExtent(nameScale, x - NAME_EDGE_PADDING, -bounds.getMinX());
			nameScale = fitExtent(nameScale, w - NAME_EDGE_PADDING - x, bounds.getMaxX());
			nameScale = fitExtent(nameScale, y - top, -bounds.getMinY());
			nameScale = fitExtent(nameScale, bottom - y, bounds.getMaxY());
			nameScale = fitExtent(nameScale, bandPitch[slot.band()] * NAME_PITCH_FILL_RATIO * HALF_SQRT_2,
					label.getBounds2D().getHeight());
		}
		if (nameScale <= 0F) return;
		for (int i = 0; i < slots.size(); i++) {
			final NameSlot slot = slots.get(i);
			final AffineTransform transform = AffineTransform.getTranslateInstance(fx(slot.x(), reverse, w), slot.anchorY());
			transform.scale(nameScale, nameScale);
			g.setColor(slot.colour());
			g.fill(transform.createTransformedShape(labels[i]));
		}
	}

	private static float fitExtent(float scale, float available, double extent) {
		return extent > 0 ? Math.min(scale, (float) (available / extent)) : scale;
	}

	private static void drawCentredText(Graphics2D g, String text, float cx, float cy, Font font, Color color) {
		if (text == null || text.isEmpty()) {
			return;
		}
		g.setFont(font);
		g.setColor(color);
		final FontMetrics metrics = g.getFontMetrics(font);
		final Composite original = g.getComposite();
		if (Color.WHITE.equals(color)) g.setComposite(AlphaComposite.DstOut);
		g.drawString(text, cx - metrics.stringWidth(text) / 2F, cy + (metrics.getAscent() - metrics.getDescent()) / 2F);
		g.setComposite(original);
	}

}
