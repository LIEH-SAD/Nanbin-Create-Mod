package com.Nanbin.client.CRTRailwaySignEditor.editor;

import com.Nanbin.client.CRTRailwaySignEditor.render.CRTSignDataResolver;
import com.Nanbin.signage.crt.CRTSignElement;
import com.Nanbin.signage.crt.CRTSignLayout;
import org.mtr.libraries.it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import org.jetbrains.annotations.Nullable;

/**
 * CRT 导视牌编辑界面的宿主回调：把「保存布局」「MTR 数据选择」「取数据解析值」从界面里拆出来。
 *
 * <p><b>MTR 4.1 适配说明：</b>1.20.1 的实现把 MTR 的 {@code NameColorDataBase} 列表
 * （线路 / 车站 / 出口 / 站台）传给界面，再交给 {@code DashboardListSelectorScreen} 显示。
 * MTR 4.1 删掉了那个屏幕，选择器改成各数据类型的独立屏（{@code RouteListSelectorScreen} 等），
 * 本工程已把它们统一包进 {@code com.Nanbin.client.Screen.MtrSignSelectors}。
 * 因此这里把「列表」换成「按数据类型打开选择器 + 按 id 取显示名」两个更小的接口：
 * 界面不再需要持有 MTR 数据快照，选择结果直接写回元素的 {@code bindingIds}。</p>
 */
public interface CRTSignEditorHost {

	/** 当前编辑的方块位置（JS 数据屏幕需要用它查所属车站）。 */
	BlockPos getSignPos();

	/** 方块朝向（JS 整牌样式的预览/世界渲染都按它渲染，避免方向不一致）。 */
	Direction getFacing();

	/** 牌面实际格数（铁路牌 = signIds.length，墙挂牌 = 方块数 × 每块格数）；0 表示未知。 */
	int getSignCells();

	/** 保存布局到服务端（界面会做节流；关闭时也会调用一次）。 */
	void save(CRTSignLayout layout);

	/**
	 * 打开对应数据类型的 MTR 选择屏（4.1：{@code MtrSignSelectors}）。
	 *
	 * @param selectedIds 选择结果写回这里（调用方之后同步到元素的 bindingIds）
	 * @param clearBefore 打开前是否清空（多选追加时传 false）
	 * @param onChanged   选择完成后回调（界面用它刷新属性面板与预览）
	 * @return 该坐标没有可用数据、或该绑定类型不需要选择时返回 false
	 */
	boolean openBindingSelector(Screen parent, CRTSignElement.DataBinding binding,
			LongAVLTreeSet selectedIds, boolean clearBefore, @Nullable Runnable onChanged);

	/**
	 * 某个绑定 id 的显示名（属性面板回显用）。
	 * 取不到数据返回 null（界面会回退到空串）。
	 */
	@Nullable
	String describeId(CRTSignElement.DataBinding binding, long id);

	/** MTR 数据解析器（预览与世界渲染共用同一份解析规则）。 */
	CRTSignDataResolver getResolver();
}
