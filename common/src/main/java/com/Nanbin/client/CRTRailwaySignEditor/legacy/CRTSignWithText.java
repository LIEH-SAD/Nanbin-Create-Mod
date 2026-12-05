package com.Nanbin.client.CRTRailwaySignEditor.legacy;

import com.Nanbin.client.Drawing.FontRenderUtils;
import com.Nanbin.client.Drawing.SignTextStyleConfig;
import com.Nanbin.signage.crt.CRTSignElement;
import com.Nanbin.signage.crt.CRTSignElementType;
import com.Nanbin.signage.crt.CRTSignPaddingConfig;
import mtr.client.CustomResources;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * 「图标 + 文字」标志（{@code signs.json} / {@code crt_signs.json} 里 {@code customText} 非空的项）
 * → 编辑器元素。
 *
 * <p><b>背景</b>：旧的格子渲染（{@code RenderCRTRailwaySign.drawSignCRT}）把文字和贴图一起画在同一个格子里：
 * 贴图（{@code small} 时缩到 0.75 格高并居中）+ 旁边两行文字（{@code customText} 用 {@code "|"}
 * 分隔中文 / 英文，{@code flipCustomText} 时文字在贴图左侧）。新版自由布局编辑器的 {@code ICON}
 * 元素只画贴图，所以选中这类标志时必须把文字**也生成成元素**，否则文字会凭空消失。</p>
 *
 * <p>拆分规则：</p>
 * <ul>
 *   <li>{@code ICON} 元素：{@code icon = 标志 id}；{@code small} 标志用 0.125 内边距把贴图还原成
 *       0.75 格高（旧渲染同款），其余贴图铺满行高；标志自带底色时一并带上；</li>
 *   <li>{@code BILINGUAL_TEXT} 元素：{@code customText} 按 {@code "|"} 拆成中/英两行，
 *       文字颜色按底色明暗取黑/白（与旧渲染的 {@code isLightBackground} 一致），
 *       {@code flipCustomText} 时排在图标左边，否则排在右边。</li>
 * </ul>
 *
 * <p><b>内边距来源</b>：图标元素优先取 {@code signs.json} 里该标志显式配置的 {@code padding}
 * （数字或四边对象都支持），没配的沿用 {@code small} → 0.125、其余 → 0 的硬编码值；
 * 文字元素竖向边距只在 {@code defaults.textSignPadding} 显式配置时覆盖（缺省仍为 0.15），
 * 横向恒为 0.08。这样未配置的标志外观与旧版完全一致。</p>
 *
 * <p>所有尺寸都是行高比例，行高变化时图标与文字会一起等比缩放。</p>
 */
public final class CRTSignWithText {

	/** {@code small} 标志：旧渲染把贴图画成 0.75 格高并居中 → 上下左右各 0.125 行高内边距。 */
	private static final float SMALL_ICON_PADDING = 0.125F;
	/** 文字元素上下内边距（行高比例）：越小字号越大；取 0.15 让 3 格宽牌也能放下常见 4 字标签。 */
	private static final float TEXT_PADDING_VERTICAL = 0.15F;
	/** 文字元素左右内边距（行高比例）。 */
	private static final float TEXT_PADDING_HORIZONTAL = 0.08F;
	private static final int DARK_TEXT_COLOR = 0xFF000000;
	private static final int LIGHT_TEXT_COLOR = 0xFFFFFFFF;

	private CRTSignWithText() {
	}

	/** 该标志是否带 {@code customText}（需要拆成「图标 + 文字」）。 */
	public static boolean hasText(@Nullable String signId) {
		final CustomResources.CustomSign sign = CRTSignRegistry.getSign(signId);
		return sign != null && sign.hasCustomText() && !isDataBoundSign(signId);
	}

	/**
	 * 数据绑定类特殊标志：它们的 {@code customText} 只是占位（{@code "..."} / {@code "上班"}），
	 * 真正内容由 MTR 数据提供，不能当成要显示的文字拆出来。
	 */
	private static boolean isDataBoundSign(String signId) {
		return signId.startsWith("crt_route_name")
				|| signId.startsWith("crt_route_number")
				|| signId.startsWith("crt_station_name")
				|| signId.startsWith("nanbin_custom_text");
	}

	/**
	 * 把带文字的标志展开成编辑器元素。
	 *
	 * @return {@code null} 表示不是「图标 + 文字」标志（调用方按普通图标 / 普通元素处理）；
	 *         否则返回 1~2 个元素（图标 + 可选文字，顺序按 {@code flipCustomText}）
	 */
	@Nullable
	public static List<CRTSignElement> expand(@Nullable String signId) {
		if (signId == null) {
			return null;
		}
		final CustomResources.CustomSign sign = CRTSignRegistry.getSign(signId);
		if (sign == null || !sign.hasCustomText() || isDataBoundSign(signId)) {
			return null;
		}
		final CRTSignElement icon = createIconElement(signId, sign);
		final CRTSignElement text = createTextElement(signId, sign);
		logExpansion(signId, icon, text);
		final List<CRTSignElement> elements = new ArrayList<>(text == null ? 1 : 2);
		if (text != null && sign.flipCustomText) {
			// 旧渲染：flipCustomText 时文字画在贴图左侧
			elements.add(text);
			elements.add(icon);
		} else {
			elements.add(icon);
			if (text != null) {
				elements.add(text);
			}
		}
		return elements;
	}

	/**
	 * {@code customText} → {@code [中文, English]}。
	 *
	 * <p>格式沿用 MTR：用 {@code "|"} 分隔两行；没有分隔符时按内容判断——
	 * 含 CJK 的放中文行，否则放英文行。两段都含/都不含 CJK 时保持原顺序。</p>
	 */
	public static String[] splitText(@Nullable String customText) {
		final String[] result = {"", ""};
		if (customText == null) {
			return result;
		}
		final String trimmed = customText.trim();
		if (trimmed.isEmpty()) {
			return result;
		}
		final String[] parts = trimmed.split("\\|", -1);
		final String first = parts.length > 0 ? parts[0].trim() : "";
		final String second = parts.length > 1 ? parts[1].trim() : "";
		final boolean firstCjk = !first.isEmpty() && FontRenderUtils.containsCjk(first);
		final boolean secondCjk = !second.isEmpty() && FontRenderUtils.containsCjk(second);
		if (!firstCjk && secondCjk) {
			// 顺序反了（英文行在前）：交换，保证中文行永远是第一行
			result[0] = second;
			result[1] = first;
		} else if (second.isEmpty() && !first.isEmpty() && !firstCjk) {
			// 只有一行且不是中文：按英文行处理（旧渲染里非 CJK 行用小号字）
			result[1] = first;
		} else {
			result[0] = first;
			result[1] = second;
		}
		return result;
	}

	/**
	 * 图标元素：内边距优先取 {@code signs.json} 里该标志显式配置的 {@code padding}；没配的沿用旧渲染的取值
	 * （{@code small} → 0.125 把贴图缩到 0.75 格，其余铺满行高），未配置的标志外观因此不变；保留标志自带底色。
	 */
	private static CRTSignElement createIconElement(String signId, CustomResources.CustomSign sign) {
		final CRTSignElement icon = new CRTSignElement(CRTSignElementType.ICON);
		icon.setIcon(signId);
		icon.paddingAuto = false;
		if (CRTSignPaddingConfig.hasSignPadding(signId)) {
			// 显式配置：数字与四边对象都已在配置类里解析成四边；基准跟着配置走（与 setIcon 语义一致）
			final CRTSignPaddingConfig.Padding configured = CRTSignPaddingConfig.paddingFor(
					CRTSignElementType.ICON, signId);
			icon.paddingTop = configured.top;
			icon.paddingBottom = configured.bottom;
			icon.paddingLeft = configured.left;
			icon.paddingRight = configured.right;
			icon.paddingBase = configured.base;
		} else if (sign.small) {
			icon.paddingTop = SMALL_ICON_PADDING;
			icon.paddingBottom = SMALL_ICON_PADDING;
			icon.paddingLeft = SMALL_ICON_PADDING;
			icon.paddingRight = SMALL_ICON_PADDING;
		} else {
			icon.paddingTop = 0.0F;
			icon.paddingBottom = 0.0F;
			icon.paddingLeft = 0.0F;
			icon.paddingRight = 0.0F;
		}
		if (sign.backgroundColor != 0) {
			icon.backgroundColor = sign.backgroundColor | 0xFF000000;
		}
		return icon;
	}

	/** 文字元素：customText 拆成双语两行；颜色按底色明暗取黑/白；无文字时返回 null。 */
	@Nullable
	private static CRTSignElement createTextElement(String signId, CustomResources.CustomSign sign) {
		final String[] parts = splitText(sign.customText);
		if (parts[0].isEmpty() && parts[1].isEmpty()) {
			return null;
		}
		final CRTSignElement text = new CRTSignElement(CRTSignElementType.BILINGUAL_TEXT);
		text.textZh = parts[0];
		text.textEn = parts[1];
		// 旧渲染两行都左对齐（flip 时右对齐）
		text.align = sign.flipCustomText ? CRTSignElement.TextAlign.RIGHT : CRTSignElement.TextAlign.LEFT;
		text.paddingAuto = false;
		// 竖向边距只有 signs.json 的 defaults.textSignPadding 显式配置时才覆盖；横向沿用 0.08
		// （原来的 0.15 : 0.08 是固定比例，凭空给横向编一个映射会让未配置的标志外观突变）。
		final float textSignPadding = CRTSignPaddingConfig.textSignPadding();
		final boolean textPaddingConfigured = !Float.isNaN(textSignPadding);
		final float verticalPadding = textPaddingConfigured ? textSignPadding : TEXT_PADDING_VERTICAL;
		text.paddingTop = verticalPadding;
		text.paddingBottom = verticalPadding;
		text.paddingLeft = TEXT_PADDING_HORIZONTAL;
		text.paddingRight = TEXT_PADDING_HORIZONTAL;
		if (textPaddingConfigured) {
			// 基准同步成配置值，用户切回自动边距时也按配置算
			text.paddingBase = verticalPadding;
		}
		final SignTextStyleConfig.SignTextStyle style = SignTextStyleConfig.get(signId);
		if (style != null && style.hasColor()) {
			text.color = style.textColor;
		} else {
			text.color = isLightBackground(sign.backgroundColor) ? DARK_TEXT_COLOR : LIGHT_TEXT_COLOR;
		}
		// 深底标志（如灰底白字的 *_gray）把底色一并带到文字元素上：
		// 布局里每个元素各自带背景，文字元素不铺底色时白字会直接贴在白色牌面/卡片上而看不见。
		if (sign.backgroundColor != 0) {
			text.backgroundColor = sign.backgroundColor | 0xFF000000;
		}
		text.bold = style != null && style.textBold;
		return text;
	}

	/**
	 * 「图标 + 文字」展开日志：每次 {@link #expand(String)} 只打一行（元素创建时触发，不随帧重复）。
	 *
	 * <pre>CRT sign-with-text expand id=nanbin_xxx iconPadding=0.1 textPadding=0.15 source=signs:nanbin_xxx</pre>
	 *
	 * <p>{@code legacy} 表示该段内边距仍是硬编码值（signs.json 没配），{@code none} 表示没有文字元素。</p>
	 */
	private static void logExpansion(String signId, CRTSignElement icon, @Nullable CRTSignElement text) {
		final boolean iconConfigured = CRTSignPaddingConfig.hasSignPadding(signId);
		final boolean textConfigured = !Float.isNaN(CRTSignPaddingConfig.textSignPadding());
		com.Nanbin.Init.LOGGER.info("CRT sign-with-text expand id={} iconPadding={} textPadding={} source={}",
				signId,
				iconConfigured ? formatSides(icon) : "legacy",
				text == null ? "none" : (textConfigured ? formatSides(text) : "legacy"),
				iconConfigured ? "signs:" + signId : "legacy");
	}

	/** 四边内边距 → 日志文本：四边相同时写一个数，否则 {@code top/right/bottom/left}。 */
	private static String formatSides(CRTSignElement element) {
		if (element.paddingTop == element.paddingRight && element.paddingRight == element.paddingBottom
				&& element.paddingBottom == element.paddingLeft) {
			return Float.toString(element.paddingTop);
		}
		return element.paddingTop + "/" + element.paddingRight + "/" + element.paddingBottom + "/"
				+ element.paddingLeft;
	}

	/** 与旧渲染 {@code RenderCRTRailwaySign.isLightBackground} 同一套亮度判断；未设底色按白底处理。 */
	private static boolean isLightBackground(int argb) {
		if ((argb & 0xFFFFFF) == 0) {
			// 未设置底色（JSON 里缺省）→ 旧渲染按白色格子处理
			return true;
		}
		final int r = (argb >> 16) & 0xFF;
		final int g = (argb >> 8) & 0xFF;
		final int b = argb & 0xFF;
		return (r * 299 + g * 587 + b * 114) / 1000 > 128;
	}
}
