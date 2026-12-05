package com.Nanbin.mapping;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawableHelper;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.text.OrderedText;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Matrix4f;

/**
 * 1.20+ {@code net.minecraft.client.gui.DrawContext} 在 1.19.2 上的最小兼容层。
 *
 * <p>MTR 4.x 的界面代码（导视牌编辑器、导视墙、站台信息等）按 1.20 的 DrawContext 书写，
 * 1.19.2 没有这个类型，GUI 绘制入口是 {@link DrawableHelper} + {@link MatrixStack}。
 * 这里用同名方法把它们接回来，移植文件只需把类型换成这个类即可。</p>
 *
 * <p>继承 {@link DrawableHelper} 是为了拿到它 protected 的 fill / 渐变等静态方法；
 * 文字绘制走 {@link TextRenderer#draw(Text, int, int, int, boolean, Matrix4f, net.minecraft.client.render.VertexConsumerProvider, boolean, int, int)}
 * 这个公开重载，避免再依赖 protected 辅助方法。</p>
 */
public final class CompatDrawContext extends DrawableHelper {

	private final MatrixStack matrices;

	public CompatDrawContext(MatrixStack matrices) {
		this.matrices = matrices == null ? new MatrixStack() : matrices;
	}

	public CompatDrawContext() {
		this.matrices = new MatrixStack();
	}

	public MatrixStack getMatrices() {
		return matrices;
	}

	public int getScaledWindowWidth() {
		return MinecraftClient.getInstance().getWindow().getScaledWidth();
	}

	public int getScaledWindowHeight() {
		return MinecraftClient.getInstance().getWindow().getScaledHeight();
	}

	// ------------------------------------------------------------------ 填充

	public void fill(int x1, int y1, int x2, int y2, int color) {
		fill(matrices, x1, y1, x2, y2, color);
	}

	public void fillGradient(int x1, int y1, int x2, int y2, int colorStart, int colorEnd) {
		fillGradient(matrices, x1, y1, x2, y2, colorStart, colorEnd);
	}

	public void drawHorizontalLine(int x1, int x2, int y, int color) {
		fill(x1, y, x2, y + 1, color);
	}

	public void drawVerticalLine(int x, int y1, int y2, int color) {
		fill(x, y1, x + 1, y2, color);
	}

	// ------------------------------------------------------------------ 贴图

	public void drawTexture(Identifier texture, int x, int y, int width, int height, float u, float v, int uWidth, int vHeight, int textureWidth, int textureHeight) {
		RenderSystem.setShaderTexture(0, texture);
		DrawableHelper.drawTexture(matrices, x, y, width, height, u, v, uWidth, vHeight, textureWidth, textureHeight);
	}

	public void drawTexture(Identifier texture, int x, int y, int u, int v, int width, int height) {
		drawTexture(texture, x, y, width, height, u, v, width, height, 256, 256);
	}

	/** 1.20 的 9 参数版本：u/v 为像素坐标，尺寸取 width/height。 */
	public void drawTexture(Identifier texture, int x, int y, float u, float v, int width, int height, int textureWidth, int textureHeight) {
		RenderSystem.setShaderTexture(0, texture);
		DrawableHelper.drawTexture(matrices, x, y, width, height, u, v, width, height, textureWidth, textureHeight);
	}

	// ------------------------------------------------------------------ 文字

	public void drawText(TextRenderer textRenderer, Text text, int x, int y, int color, boolean shadow) {
		textRenderer.draw(text, x, y, color, shadow, matrices.peek().getPositionMatrix(), MinecraftClient.getInstance().getBufferBuilders().getEntityVertexConsumers(), true, 0, 0xF000F0);
	}

	public void drawText(TextRenderer textRenderer, String text, int x, int y, int color, boolean shadow) {
		drawText(textRenderer, Text.literal(text), x, y, color, shadow);
	}

	public void drawText(TextRenderer textRenderer, OrderedText text, int x, int y, int color, boolean shadow) {
		textRenderer.draw(text, x, y, color, shadow, matrices.peek().getPositionMatrix(), MinecraftClient.getInstance().getBufferBuilders().getEntityVertexConsumers(), true, 0, 0xF000F0);
	}

	public void drawTextWithShadow(TextRenderer textRenderer, Text text, int x, int y, int color) {
		drawText(textRenderer, text, x, y, color, true);
	}

	public void drawTextWithShadow(TextRenderer textRenderer, String text, int x, int y, int color) {
		drawText(textRenderer, Text.literal(text), x, y, color, true);
	}

	public void drawCenteredTextWithShadow(TextRenderer textRenderer, Text text, int centerX, int y, int color) {
		drawText(textRenderer, text, centerX - textRenderer.getWidth(text) / 2, y, color, true);
	}

	public void drawCenteredTextWithShadow(TextRenderer textRenderer, String text, int centerX, int y, int color) {
		drawCenteredTextWithShadow(textRenderer, Text.literal(text), centerX, y, color);
	}

}
