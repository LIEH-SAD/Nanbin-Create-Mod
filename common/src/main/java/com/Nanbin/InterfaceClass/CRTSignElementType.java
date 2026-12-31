package com.Nanbin.InterfaceClass;

import java.util.Locale;

/**
 * CRT（重庆轨道交通）导视牌的元素类型，与开源项目 CRT-Sign-Web-Editor 的
 * {@code ELEMENT_TYPES}（js/state.js）一一对应。
 *
 * <p>网页端类型名使用小写连字符（如 {@code "bilingual-text"}），
 * 本枚举的 {@link #id} 与之一致，方便以后直接导入/导出网页项目 JSON。
 * 唯一例外是 {@link #EXIT_INFO}（本 mod 扩展的出口信息条），网页端没有对应类型。</p>
 */
public enum CRTSignElementType {

	ARROW("arrow"),
	BILINGUAL_TEXT("bilingual-text"),
	SMALL_BILINGUAL_TEXT("small-bilingual-text"),
	BIG_NUMBER("big-number"),
	NUMBER_LINE("number-line"),
	TEXT_LINE("text-line"),
	/**
	 * 线路单色带（本 mod 扩展，网页编辑器没有此类型）：与数字线路相同的线路色条，
	 * 但不显示线路号与「号线 / Line」标签，只剩纯色带。
	 */
	LINE_BAND("line-band"),
	ENTRANCE("entrance"),
	EXIT("exit"),
	/**
	 * 出口信息条（本 mod 扩展，网页编辑器没有此类型）：箭头 + 出口编号 + 「出口 / Exit」标签 +
	 * 中英双语目的地列表，内容来自 MTR 4.0 的 {@code StationExit}。
	 */
	EXIT_INFO("exit-info"),
	ROUTE_INFO("route-info"),
	/**
	 * 双层文字（本 mod 扩展，网页编辑器没有此类型）：多组「中文上 / 英文下」文字，
	 * 按 1 或 2 层排布，用于出口牌上的街道名称列表（标准 1-1-6 的「街道名称」组）。
	 */
	BILINGUAL_GRID("bilingual-grid"),
	SPACE("space"),
	ICON("icon");

	/** 网页端（以及本 mod 存档 JSON）使用的类型名。 */
	public final String id;

	CRTSignElementType(String id) {
		this.id = id;
	}

	/**
	 * 按网页端的类型名解析；未知类型返回 null（与网页 sanitizeElement 剔除未知元素的行为一致）。
	 *
	 * <p>容错：类型名里的分隔符允许是 {@code -} 或 {@code _}（网页端用连字符，
	 * 但从网页项目导入 / 其它工具生成的存档可能用下划线）。两种写法都识别，
	 * 避免「整块牌的所有元素都被当成未知类型丢弃」——那会让牌面只剩一块底色。</p>
	 */
	public static CRTSignElementType fromId(String id) {
		if (id == null) {
			return null;
		}
		final String normalized = id.trim().toLowerCase(Locale.ROOT).replace('_', '-');
		for (final CRTSignElementType type : values()) {
			if (type.id.equals(normalized)) {
				return type;
			}
		}
		return null;
	}
}
