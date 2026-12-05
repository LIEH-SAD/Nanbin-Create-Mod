import com.Nanbin.client.Drawing.CustomFontTextureCache;
import com.Nanbin.client.Drawing.FittedTextRenderer;
import net.minecraft.client.texture.NativeImage;

import java.awt.Color;

/** 直接测「文本 -> NativeImage」：字体是否加载、图像是否有像素。 */
public final class TextProbe {

	public static void main(String[] args) {
		for (final CustomFontTextureCache.FontType type : new CustomFontTextureCache.FontType[]{
				CustomFontTextureCache.FontType.SOURCE_HAN_REGULAR,
				CustomFontTextureCache.FontType.SOURCE_SANS_REGULAR}) {
			final java.awt.Font font = CustomFontTextureCache.instance.getJavaFont(type);
			System.out.println("font " + type + " = " + (font == null ? "NULL" : font.getFontName()));
			if (font == null) {
				continue;
			}
			for (final String text : new String[]{"\u7ad9\u540d", "Station"}) {
				for (final int size : new int[]{80, 24, 8}) {
					final NativeImage image = FittedTextRenderer.render(text, font, size, Color.BLACK, false);
					if (image == null) {
						System.out.println("  '" + text + "' size=" + size + " -> NULL");
						continue;
					}
					int painted = 0;
					int maxA = 0;
					for (int y = 0; y < image.getHeight(); y++) {
						for (int x = 0; x < image.getWidth(); x++) {
							final int a = (image.getColor(x, y) >>> 24) & 0xFF;
							if (a > 0) {
								painted++;
							}
							maxA = Math.max(maxA, a);
						}
					}
					System.out.println("  '" + text + "' size=" + size + " -> " + image.getWidth() + "x" + image.getHeight()
							+ " paintedPx=" + painted + " maxA=" + maxA);
				}
			}
		}
	}
}
