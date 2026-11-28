package com.Nanbin.dev;

import com.Nanbin.client.CRTRailwaySignEditor.render.CRTSignLayoutPainter;
import com.Nanbin.client.Screen.CRTSignEditorScreen;
import com.Nanbin.client.Screen.CRTSignJsonScreen;
import com.Nanbin.client.Screen.JSSignSelectorScreen;
import com.Nanbin.client.Screen.NanbinConfigScreen;
import com.Nanbin.client.Screen.RailwaySignClearConfirmScreen;
import com.Nanbin.client.Screen.StationInfoScreen;
import com.Nanbin.client.Screen.TicketMachineScreen;
import com.Nanbin.signage.crt.CRTSignDataContext;
import com.Nanbin.signage.crt.CRTSignElement;
import com.Nanbin.signage.crt.CRTSignElementType;
import com.Nanbin.signage.crt.CRTSignLayout;
import org.mtr.mapping.holder.BlockPos;
import org.mtr.mapping.holder.MinecraftClient;
import org.mtr.mapping.holder.Screen;
import org.mtr.mapping.mapper.ScreenExtension;
import org.mtr.mapping.mapper.TextHelper;

import org.lwjgl.opengl.GL11;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.ByteBuffer;

/**
 * 开发期 GUI 冒烟截图：设置环境变量 {@code NANBIN_GUITOUR=<输出目录>} 启动客户端后，
 * 等标题界面加载完，依次打开若干个自研 Screen 截图，最后自动退出游戏。
 *
 * <p>只用于本地冒烟验证（发布包里没有调用点也不会执行），不要在生产环境打开。</p>
 */
public final class GuiShotTour {

	private static final int WAIT_TICKS_BEFORE_START = 220;
	private static final int SETTLE_TICKS_PER_SCREEN = 30;

	private static final String[] NAMES = {
			"00_title",
			"01_config",
			"02_js_selector",
			"03_json_import",
			"04_editor_layout",
			"05_station_info",
			"06_ticket_machine",
			"07_clear_confirm"
	};

	private static File outDir;
	private static int ticks;
	private static int step = -1;
	private static int settle;

	private GuiShotTour() {
	}

	public static void init() {
		final String dir = System.getenv("NANBIN_GUITOUR");
		if (dir == null || dir.isEmpty()) {
			return;
		}
		outDir = new File(dir);
		//noinspection ResultOfMethodCallIgnored
		outDir.mkdirs();
		com.Nanbin.mapping.Registry.CLIENT_REGISTRY.eventRegistryClient.registerEndClientTick(GuiShotTour::tick);
	}

	private static void tick() {
		try {
			final MinecraftClient client = MinecraftClient.getInstance();
			if (client == null) {
				return;
			}
			ticks++;
			if (step < 0) {
				if (ticks < WAIT_TICKS_BEFORE_START) {
					return;
				}
				capture("00_title");
				step = 1;
				openStep(client);
				return;
			}
			if (settle > 0) {
				settle--;
				return;
			}
			capture(NAMES[step]);
			step++;
			if (step >= NAMES.length) {
				finish(client);
			} else {
				openStep(client);
			}
		} catch (Throwable t) {
			System.err.println("[GuiShotTour] tick failed: " + t);
			t.printStackTrace();
			finish(MinecraftClient.getInstance());
		}
	}

	private static void openStep(MinecraftClient client) {
		settle = SETTLE_TICKS_PER_SCREEN;
		try {
			final ScreenExtension screen = createScreen(step);
			client.openScreen(screen == null ? null : new Screen(screen));
		} catch (Throwable t) {
			System.err.println("[GuiShotTour] failed to open " + NAMES[step] + ": " + t);
		}
	}

	private static ScreenExtension createScreen(int index) {
		switch (index) {
			case 1:
				return new NanbinConfigScreen();
			case 2:
				return new JSSignSelectorScreen(null, null, id -> {
				});
			case 3: {
				final CRTSignLayout layout = sampleLayout();
				return new CRTSignJsonScreen(null, CRTSignJsonScreen.Mode.IMPORT, layout.toJson(), json -> {
				});
			}
			case 4:
				return new CRTSignEditorScreen(null, BlockPos.fromLong(0L), sampleLayout(), CRTSignDataContext.EMPTY, null);
			case 5:
				return new StationInfoScreen(BlockPos.fromLong(0L), "https://example.com/", false);
			case 6:
				return new TicketMachineScreen(0);
			case 7:
				return new RailwaySignClearConfirmScreen(null, TextHelper.literal("Clear this CRT sign?"), () -> {
				});
			default:
				return null;
		}
	}

	private static CRTSignLayout sampleLayout() {
		final CRTSignLayout layout = CRTSignLayout.createBlank(8);
		if (layout.rows.isEmpty()) {
			return layout;
		}
		final String rowId = layout.rows.get(0).id;

		final CRTSignElement arrow = new CRTSignElement(CRTSignElementType.ARROW);
		layout.addElement(rowId, arrow);

		final CRTSignElement station = new CRTSignElement(CRTSignElementType.BILINGUAL_TEXT);
		station.textZh = "南滨";
		station.textEn = "Nanbin";
		layout.addElement(rowId, station);

		final CRTSignElement line = new CRTSignElement(CRTSignElementType.NUMBER_LINE);
		line.code = "1";
		line.text = "1号线";
		line.textColor = 0xFF000000;
		layout.addElement(rowId, line);

		final CRTSignElement exit = new CRTSignElement(CRTSignElementType.EXIT);
		exit.text = "A";
		layout.addElement(rowId, exit);
		return layout;
	}

	private static void capture(String name) {
		final MinecraftClient client = MinecraftClient.getInstance();
		final int width = client.getWindow().getFramebufferWidth();
		final int height = client.getWindow().getFramebufferHeight();
		if (width <= 0 || height <= 0) {
			return;
		}
		final ByteBuffer buffer = ByteBuffer.allocateDirect(width * height * 4);
		GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 1);
		try {
			GL11.glReadBuffer(GL11.GL_FRONT);
			GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buffer);
		} catch (Throwable t) {
			GL11.glReadBuffer(GL11.GL_BACK);
			GL11.glReadPixels(0, 0, width, height, GL11.GL_RGBA, GL11.GL_UNSIGNED_BYTE, buffer);
		}
		final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
		for (int y = 0; y < height; y++) {
			for (int x = 0; x < width; x++) {
				final int i = ((height - 1 - y) * width + x) * 4;
				final int r = buffer.get(i) & 0xFF;
				final int g = buffer.get(i + 1) & 0xFF;
				final int b = buffer.get(i + 2) & 0xFF;
				image.setRGB(x, y, (r << 16) | (g << 8) | b);
			}
		}
		try {
			ImageIO.write(image, "png", new File(outDir, name + ".png"));
			System.out.println("[GuiShotTour] saved " + name + ".png (" + width + "x" + height + ")");
		} catch (Exception e) {
			System.err.println("[GuiShotTour] failed to save " + name + ": " + e);
		}
	}

	private static void finish(MinecraftClient client) {
		try {
			ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "png", new File(outDir, "done.png"));
		} catch (Exception ignored) {
		}
		System.out.println("[GuiShotTour] finished, stopping game");
		try {
			CRTSignLayoutPainter.clearCaches();
		} catch (Throwable ignored) {
		}
		client.stop();
	}
}
