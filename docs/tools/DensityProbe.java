import com.Nanbin.client.CRTRailwaySignEditor.render.CRTSignLayoutFrame;
import com.Nanbin.client.CRTRailwaySignEditor.render.CRTSignLayoutPainter;
import com.Nanbin.client.JavaScriptSupport.JSDrawSink;
import com.Nanbin.client.JavaScriptSupport.JSSignTextureBaker;
import com.Nanbin.signage.crt.CRTSignDataContext;
import com.Nanbin.signage.crt.CRTSignLayout;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.util.Identifier;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** 用真实烘焙密度调 drawInternal，验证降密度后文字是否仍有像素。 */
public final class DensityProbe extends JSDrawSink {

	private int rects;
	private int images;
	private int textured;
	private int totalTextPixels;

	public static void main(String[] args) throws Exception {
		final String json = Files.readString(Path.of(args[0]), StandardCharsets.UTF_8);
		final CRTSignLayout layout = CRTSignLayout.fromJson(json);
		layout.normalizeGeometry(12);
		final CRTSignLayoutFrame frame = CRTSignLayoutPainter.layout(layout, CRTSignDataContext.EMPTY);
		final float density = args.length > 1 ? Float.parseFloat(args[1]) : 1.0F;
		System.out.println("frame=" + frame.width + "x" + frame.height + " density=" + density);

		final Method m = CRTSignLayoutPainter.class.getDeclaredMethod("drawInternal", JSDrawSink.class, CRTSignLayoutFrame.class, float.class);
		m.setAccessible(true);
		final DensityProbe sink = new DensityProbe();
		try {
			m.invoke(null, sink, frame, density);
		} catch (Throwable e) {
			System.out.println("drawInternal threw: " + (e.getCause() == null ? e : e.getCause()));
		}
		System.out.println("rects=" + sink.rects + " textures=" + sink.textured + " images=" + sink.images
				+ " totalTextPixels=" + sink.totalTextPixels);
	}

	@Override
	public void drawTexture(Identifier textureId, float x, float y, float width, float height, int color) {
		textured++;
	}

	@Override
	public void drawImage(NativeImage image, float x, float y, float width, float height, int color) {
		images++;
		for (int py = 0; py < image.getHeight(); py++) {
			for (int px = 0; px < image.getWidth(); px++) {
				if (((image.getColor(px, py) >>> 24) & 0xFF) > 0) {
					totalTextPixels++;
				}
			}
		}
	}

	@Override
	public void drawRotatedQuad(float centerX, float centerY, float width, float height, float radians, int color) {
	}

	@Override
	public void fillRect(float x, float y, float width, float height, int color) {
		rects++;
	}
}
