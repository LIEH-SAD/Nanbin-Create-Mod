import com.Nanbin.client.CRTRailwaySignEditor.render.CRTSignLayoutFrame;
import com.Nanbin.client.CRTRailwaySignEditor.render.CRTSignLayoutPainter;
import com.Nanbin.signage.crt.CRTSignDataContext;
import com.Nanbin.signage.crt.CRTSignLayout;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** 离屏探针：用工程已编译类跑 layout()，打印每个元素的 metrics 是否可绘制。 */
public final class LayoutProbe {

	public static void main(String[] args) throws Exception {
		final String json = Files.readString(Path.of(args[0]), StandardCharsets.UTF_8);
		final CRTSignLayout layout = CRTSignLayout.fromJson(json);
		if (layout == null) {
			System.out.println("layout=null (fromJson failed)");
			return;
		}
		layout.normalizeGeometry(12);
		System.out.println("layout rows=" + layout.rows.size() + " rowHeight=" + layout.rowHeight
				+ " width=" + layout.width + " jsStyle=" + layout.jsStyleId);
		final CRTSignLayoutFrame frame = CRTSignLayoutPainter.layout(layout, CRTSignDataContext.EMPTY);
		System.out.println("frame=" + frame.width + "x" + frame.height + " rows=" + frame.rows.size());
		for (final CRTSignLayoutFrame.RowFrame row : frame.rows) {
			System.out.println("  row " + row.rowIndex + " y=" + row.y + " h=" + row.height + " elements=" + row.elements.size());
			for (final CRTSignLayoutFrame.ElementFrame ef : row.elements) {
				final CRTSignLayoutFrame.Metrics m = ef.metrics;
				if (m == null) {
					System.out.println("    [" + ef.index + "] " + ef.element.type.id + " metrics=null");
					continue;
				}
				System.out.println("    [" + ef.index + "] " + ef.element.type.id
						+ " x=" + ef.x + " w=" + ef.width + " label=" + (m.label != null)
						+ " zh=" + m.textZh + " en=" + m.textEn
						+ " font=" + m.fontType + " fontSize=" + m.fontSize
						+ " numberEntries=" + m.numberEntries.size() + " glyphs=" + m.glyphs.size()
						+ " zhSize=" + (m.label == null ? "-" : m.label.zhSize)
						+ " zhW=" + (m.label == null ? "-" : m.label.zhW));
			}
		}
	}
}
