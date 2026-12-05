package com.Nanbin.client.Render;

import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;

/** 墙挂指示牌2 的渲染器：几何与光照与 1 相同（模型/贴图由方块资源区分）。 */
public class RenderCRTRailwaySignWall2<T extends com.Nanbin.Registry.RegBlock.BlockCRTRailwaySignWall2.BlockEntity> extends RenderCRTRailwaySignWall1<T> {

	public RenderCRTRailwaySignWall2(BlockEntityRendererFactory.Context context) {
		super(context);
	}
}
