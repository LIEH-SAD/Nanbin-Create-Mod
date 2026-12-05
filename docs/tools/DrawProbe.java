import com.Nanbin.client.CRTRailwaySignEditor.render.CRTSignLayoutFrame;
import com.Nanbin.client.CRTRailwaySignEditor.render.CRTSignLayoutPainter;
import com.Nanbin.client.JavaScriptSupport.JSDrawSink;
import com.Nanbin.signage.crt.CRTSignDataContext;
import com.Nanbin.signage.crt.CRTSignElement;
import com.Nanbin.signage.crt.CRTSignElementType;
import com.Nanbin.signage.crt.CRTSignLayout;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.util.Identifier;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** 记录型 sink：统计绘制调用，并检查 drawImage 的图像是否真有像素。 */
public final class DrawProbe extends JSDrawSink {

	private int rects;
	private int textures;
	private int images;
	private final List<String> imageInfo = new ArrayList<>();

	public static void main(String[] args) throws Exception {
		final String json = Files.readString(Path.of(args[0]), StandardCharsets.UTF_8);
		final CRTSignLayout layout = CRTSignLayout.fromJson(json);
		layout.normalizeGeometry(12);
		final CRTSignLayoutFrame frame = CRTSignLayoutPainter.layout(layout, CRTSignDataContext.EMPTY);
		final DrawProbe sink = new DrawProbe();
		try {
			CRTSignLayoutPainter.draw(sink, frame, CRTSignDataContext.EMPTY);
		} catch (Throwable e) {
			System.out.println("draw threw: " + e);
		}
		sink.print("NBT layout");

		// 最小文本用例：排除图标 / MTR 数据影响
		final CRTSignLayout minimal = new CRTSignLayout();
		minimal.rows.clear();
		final CRTSignLayout.Row row = new CRTSignLayout.Row();
		minimal.rows.add(row);
		final CRTSignElement text = new CRTSignElement(CRTSignElementType.BILINGUAL_TEXT);
		text.textZh = "\u7ad9\u540d";
		text.textEn = "Station";
		row.elements.add(text);
		minimal.normalizeGeometry(4);
		final CRTSignLayoutFrame frame2 = CRTSignLayoutPainter.layout(minimal, CRTSignDataContext.EMPTY);
		final DrawProbe sink2 = new DrawProbe();
		try {
			CRTSignLayoutPainter.draw(sink2, frame2, CRTSignDataContext.EMPTY);
		} catch (Throwable e) {
			System.out.println("draw threw: " + e);
		}
		sink2.print("minimal text");
	}

	private void print(String label) {
		System.out.println("[" + label + "] rects=" + rects + " textures=" + textures + " images=" + images);
		for (final String info : imageInfo) {
			System.out.println("    " + info);
		}
	}

	@Override
	public void drawTexture(Identifier textureId, float x, float y, float width, float height, int color) {
		textures++;
	}

	@Override
	public void drawImage(NativeImage image, float x, float y, float width, float height, int color) {
		images++;
		int opaque = 0;
		int maxA = 0;
		for (int py = 0; py < image.getHeight(); py++) {
			for (int px = 0; px < image.getWidth(); px++) {
				final int a = (image.getColor(px, py) >>> 24) & 0xFF;
				if (a > 0) {
					opaque++;
				}
				maxA = Math.max(maxA, a);
			}
		}
		imageInfo.add(String.format("img %dx%d at (%.1f,%.1f) %.1fx%.1f tint=%d alphaPx=%d maxA=%d",
				image.getWidth(), image.getHeight(), x, y, width, height, color, opaque, maxA));
	}

	@Override
	public void drawRotatedQuad(float centerX, float centerY, float width, float height, float radians, int color) {
	}

	@Override
	public void fillRect(float x, float y, float width, float height, int color) {
		rects++;
	}
}
