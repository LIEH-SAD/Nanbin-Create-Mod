package com.Nanbin.client.Render;

import com.Nanbin.Init;
import com.Nanbin.Registry.RegBlock.BlockCRTRailwaySign;
import com.Nanbin.client.CRTRailwaySignEditor.render.CRTJsLayoutBake;
import com.Nanbin.client.CRTRailwaySignEditor.render.CRTSignDataResolver;
import com.Nanbin.client.CRTRailwaySignEditor.render.CRTSignLayoutPainter;
import com.Nanbin.client.Drawing.CustomFontTextureCache;
import com.Nanbin.client.Drawing.FontRenderUtils;
import com.Nanbin.client.Drawing.SignTextStyleConfig;
import com.Nanbin.client.Drawing.CustomFontTextureCache.FontType;
import com.Nanbin.client.JavaScriptSupport.JSDrawContext;
import com.Nanbin.client.JavaScriptSupport.JSDrawSink;
import com.Nanbin.client.JavaScriptSupport.JSSignConfig;
import com.Nanbin.client.JavaScriptSupport.JSSignEngine;
import com.Nanbin.client.JavaScriptSupport.JSSignTextureBaker;
import com.Nanbin.mapping.GraphicsHolder;
import com.Nanbin.packet.ClientPacketHelper;
import com.Nanbin.signage.crt.CRTSignLayout;
import it.unimi.dsi.fastutil.longs.LongAVLTreeSet;
import mtr.block.BlockRailwaySign;
import mtr.block.IBlock;
import mtr.client.ClientData;
import mtr.client.CustomResources;
import mtr.client.IDrawing;
import mtr.data.Route;
import mtr.data.Station;
import mtr.render.RenderRailwaySign;
import mtr.render.StoredMatrixTransformations;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.block.entity.BlockEntityRendererFactory;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.block.BlockState;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.MathHelper;
import org.joml.Quaternionf;
import net.minecraft.world.World;

import javax.annotation.Nullable;
import java.awt.Color;
import java.lang.Character.UnicodeScript;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import java.util.function.LongFunction;
import java.util.stream.Collectors;

public class RenderCRTRailwaySign extends RenderRailwaySign<BlockCRTRailwaySign.BlockEntityCRTRailwaySign> {
	private static final FontType FONT_TYPE;
	private static final int FONT_SIZE = 88;
	private static final float NUMBER_SCALE_BOOST = 1.35F;
	private static final float CJK_SCALE_BOOST = 1.0F;
	private static final float MODULE3_CJK_SCALE = 0.8F;
	private static final Color TEXT_COLOR;
	private static final long REFRESH_INTERVAL_MS = 1000L;
	private static final float LATIN_SCALE = 0.5F;
	private static final float LINE_GAP_RATIO = 0.0F;
	private static final float LATIN_RAISE_RATIO = 0.7F;
	private static final Identifier WHITE_TEXTURE;
	/** 渲染内容相对告示牌面板的 z 前移量：模型面板 north 面在 z=7/16=0.4375，内容需明显在其前方避免 z-fighting。 */
	private static final float SIGN_Z_OFFSET = -0.075F;

	private static final String ROUTE_NUMBER_V2 = "crt_route_name";
	private static final String ROUTE_NUMBER_V2_FLIPPED = "crt_route_name_flipped";
	/** 已记录过「烘焙失败」的牌子坐标（每个坐标只警告一次）。 */
	private static final java.util.Set<String> BAKE_FAILURES = new java.util.HashSet<>();
	/** 已记录过牌面状态的牌子坐标（每个坐标只打一次）。 */
	private static final java.util.Set<String> REPORTED_SIGN_STATES = new java.util.HashSet<>();
	private long lastRefreshTime = 0L;
	private static long lastJSRefreshTime;
	private static final long JS_REFRESH_INTERVAL_MS = 500L;

	public RenderCRTRailwaySign(BlockEntityRendererFactory.Context context) {
		// MTR 3.2.2 的 RenderRailwaySign 构造不真正使用 dispatcher（仅传给空的 super），传 null 即可。
		super(null);
	}

	public void render(BlockCRTRailwaySign.BlockEntityCRTRailwaySign entity, float tickDelta, MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, int overlay) {
		try {
			renderInner(entity, tickDelta, matrices, vertexConsumers, light, overlay);
		} catch (Exception e) {
			Init.LOGGER.error("RenderCRTRailwaySign: render failed at {}", entity.getPos(), e);
		}
	}

	/** 已打过入口日志的牌子坐标（每个坐标只打一次）。 */
	private static final java.util.Set<String> REPORTED_ENTRY = new java.util.HashSet<>();

	/**
	 * 渲染器入口日志：证明渲染器**确实被调用**，并打印后续分支所依赖的全部前提条件。
	 *
	 * <p>「世界里什么都没画出来」有三种完全不同的成因，此前都无法从日志区分：
	 * 渲染器没被调用 / {@code instanceof BlockRailwaySign} 失败 /
	 * {@code signIds.length != block.length} 导致整个方法被跳过。
	 * 这一行把三者一次性摊开，跨 MTR 版本排查时可以直接定位。</p>
	 */
	private static void logEntry(BlockPos pos, BlockState state, BlockCRTRailwaySign.BlockEntityCRTRailwaySign entity) {
		if (!REPORTED_ENTRY.add(pos.toShortString())) {
			return;
		}
		final Object blockObj = state.getBlock();
		final String[] signIds = entity.getSignIds();
		final int blockLength = blockObj instanceof BlockRailwaySign ? ((BlockRailwaySign) blockObj).length : -1;
		Init.LOGGER.info("CRT sign ENTRY at {}: block={} isRailwaySign={} block.length={} signIds.length={} lengthsMatch={} beClass={}",
				pos.toShortString(),
				blockObj.getClass().getName(),
				blockObj instanceof BlockRailwaySign,
				blockLength,
				signIds == null ? -1 : signIds.length,
				signIds != null && signIds.length == blockLength,
				entity.getClass().getName());
	}

	private void renderInner(BlockCRTRailwaySign.BlockEntityCRTRailwaySign entity, float tickDelta, MatrixStack matrices, VertexConsumerProvider vertexConsumers, int light, int overlay) {

		World world = entity.getWorld();
		if (world != null) {
			BlockPos pos = entity.getPos();
			BlockState state = world.getBlockState(pos);
			// 入口无条件日志（每个坐标一次）：用来判定「世界里什么都没画出来」到底是
			//   ① 渲染器根本没被调用（方块实体类型/渲染器注册问题）
			//   ② instanceof 判定失败（MTR 换了方块基类）
			//   ③ signIds.length != block.length（MTR 改了格子数组长度语义）→ 整个方法直接跳过
			// 这三种情况此前都不会留下任何日志，是最难查的一类。
			logEntry(pos, state, entity);
			if (state.getBlock() instanceof BlockRailwaySign) {
				BlockRailwaySign block = (BlockRailwaySign) state.getBlock();
				String[] signIds = entity.getSignIds();
				// 自由布局（网页编辑器模型）优先：新编辑器创建的牌可能没有任何旧 signIds，
				// 此时不能因"全空"提前 return，也不能只走下面的 legacy 逐格绘制。
				final String signLayoutJson = entity.getSignLayout();
				final CRTSignLayout layout = CRTSignLayout.fromJson(signLayoutJson);
				if (signIds != null && signIds.length == block.length) {
					boolean allEmpty = true;
					for (String id : signIds) {
						if (id != null && !id.isEmpty()) {
							allEmpty = false;
							break;
						}
					}
					if (allEmpty && layout == null) {
						// 牌上既没有格子内容、也没有布局数据：这块牌**还没被设计过**。
						// 必须留痕——否则用户只看到「黑框白底」，无从判断是存档没数据还是渲染失败。
						logNoLayout(pos, signIds);
						// 同时画一个明显的占位牌面：浅灰底 + 深色描边。
						// 这样在世界里一眼就能看出「这块牌还没设置内容」，而不是以为渲染坏了。
						final Direction placeholderFacing = IBlock.getStatePropertySafe(state, net.minecraft.block.HorizontalFacingBlock.FACING);
						drawEmptySignPlaceholder(matrices, vertexConsumers, block, signIds.length, placeholderFacing);
						return;
					}

					Direction facing = IBlock.getStatePropertySafe(state, net.minecraft.block.HorizontalFacingBlock.FACING);
					int[] cellBackgroundColors = new int[signIds.length];

					for (int i = 0; i < signIds.length; ++i) {
						String signId = signIds[i];
						if (signId != null) {
							CustomResources.CustomSign sign = RenderRailwaySign.getSign(signId);
							if (sign != null && sign.backgroundColor != 0) {
								cellBackgroundColors[i] = sign.backgroundColor;
							}
						}
					}

					// 自由布局（网页编辑器模型）：有布局数据时整块牌由布局绘制类烘焙成一张贴图来画；
					// 布局渲染失败才回退到下面的 legacy 逐格绘制（来源 RenderCRTRailwaySign 的「布局优先、legacy 兜底」）。
					if (layout != null) {
						matrices.push();
						matrices.translate(0.5, 0.53125, 0.5);
						matrices.multiply(new Quaternionf().rotationY(MathHelper.RADIANS_PER_DEGREE * -facing.asRotation()));
						matrices.multiply(new Quaternionf().rotationZ(MathHelper.RADIANS_PER_DEGREE * 180.0F));
						matrices.translate((float) block.getXStart() / 16.0F - 0.5F, 0.0F, SIGN_Z_OFFSET);
						boolean layoutDrawn = false;
						try {
							// 车站上下文用于出口信息条（EXIT_INFO）的目的地查询；坐标查询有 2 秒缓存
							final CRTSignDataResolver layoutData = new CRTSignDataResolver(entity::getRouteNumber, ClientPacketHelper.findStationForSelectionCached(pos));
							final boolean jsStyle = CRTJsLayoutBake.isJsStyle(layout);
							final int layoutHash = signLayoutJson == null ? 0 : signLayoutJson.hashCode();
							final JSSignTextureBaker.Baked baked = jsStyle
									? CRTJsLayoutBake.bake(layout, layoutData, "crt_layout:" + pos.toShortString(), layoutHash, facing, signIds.length)
									: CRTSignLayoutPainter.bake(layout, layoutData, "crt_layout:" + pos.toShortString(), layoutHash);
							final float plateWidth = 0.5F * (float) signIds.length;
							final float plateHeight = 0.5F;
							if (baked != null) {
								drawLayoutPlate(matrices, vertexConsumers, layout, baked, plateWidth, plateHeight, facing);
								layoutDrawn = true;
								logSignState(pos, signLayoutJson, layout, baked, true);
							} else if (jsStyle) {
								// JS 样式烘焙失败：只画牌面底色，不回退 legacy（否则会与编辑器预览不一致）
								drawLayoutBackground(matrices, vertexConsumers, layout, plateWidth, plateHeight, facing);
								layoutDrawn = true;
								logSignState(pos, signLayoutJson, layout, null, false);
							} else {
								// 布局烘焙失败：整块牌子会没有任何内容，必须在日志里留下痕迹，
								// 否则用户只看到「牌子是空的」，无从判断是字体、贴图还是布局数据的问题。
								logBakeFailure(pos, signLayoutJson);
							}
						} catch (Throwable e) {
							// 布局渲染失败时回退到 legacy 逐格渲染，不能让一块牌子把整个世界渲染搞崩
							Init.LOGGER.warn("CRT sign layout render failed at {}, falling back to cell rendering", pos.toShortString(), e);
						}
						matrices.pop();
						if (layoutDrawn) {
							return;
						}
					}

					final String styleScriptId = JSSignConfig.getStyleScriptId(signIds);

					Map<Long, String> routeNameByColor = new HashMap<>();
					for (final Route route : ClientData.ROUTES) {
						routeNameByColor.put((long) route.color, route.name);
					}

					// 仅非 JS 样式模式绘制整幅统一背景：JS 样式的背景由脚本通过 ctx 自行绘制
					// （与 MTR mixin 路径一致，避免背景矩形与 JS 半透明内容同层冲突闪烁）。
					// 非 JS 牌始终给整幅背景（无格子背景色则默认白底）。
					if (styleScriptId == null) {
						int unifiedBg = 0;
						for (int i = 0; i < signIds.length; ++i) {
							if (signIds[i] != null && !signIds[i].isEmpty() && cellBackgroundColors[i] != 0) {
								unifiedBg = cellBackgroundColors[i];
								break;
							}
						}

						int bgColor = unifiedBg != 0 ? unifiedBg : 16777215;
						int newBackgroundColor = bgColor | -16777216;
						// 复制 RenderCRTStationName1 的工作模式：用 render 传入的 matrices + relative 变换 + 局部 vertexConsumers
						matrices.push();
						matrices.translate(0.5, 0.53125, 0.5);
						matrices.multiply(new Quaternionf().rotationY(MathHelper.RADIANS_PER_DEGREE * -facing.asRotation()));
						matrices.multiply(new Quaternionf().rotationZ(MathHelper.RADIANS_PER_DEGREE * 180.0F));
						matrices.translate((float) block.getXStart() / 16.0F - 0.5F, 0.0F, SIGN_Z_OFFSET);
						// 背景：沿 z 后移 0.003125，使背景平面与格子内容平面存在稳定深度差，
						// 内容画在背景前，避免半透明层内互相闪烁。
						// 渲染层必须用「实体顶点格式」：
						//   不能用 MoreRenderLayers.getLight()——它实际是 RenderLayer.getBeaconBeam()
						//   （信标光柱层：方块顶点格式、不写深度、关背面剔除），
						//   而 IDrawing.drawTexture 写出的是实体格式顶点（含 overlay / normal），格式不匹配。
						//   A/B 实测该层会让白底板变成不透明的死白、并破坏与内容的深度关系。
						matrices.push();
						matrices.translate(0.0F, 0.0F, 0.003125F);
						final RenderLayer bgLayer = RenderLayer.getEntityTranslucent(WHITE_TEXTURE);
						final VertexConsumer bgConsumer = vertexConsumers.getBuffer(bgLayer);
						IDrawing.drawTexture(matrices, bgConsumer, 0.0F, 0.0F, 0.5F * (float) signIds.length, 0.5F, 0.0F, 0.0F, 1.0F, 1.0F, facing, newBackgroundColor, 15728880);
						matrices.pop();
						matrices.pop();
					}

					if (styleScriptId != null) {
						Map<Long, String> routeNumberMap = new HashMap<>();
						for (long color : entity.getSelectedIds()) {
							String number = entity.getRouteNumber(color);
							if (number != null && !number.isEmpty()) {
								routeNumberMap.put(color, number);
							}
						}

						int jsBackgroundColor = cellBackgroundColors[0] != 0 ? cellBackgroundColors[0] : 0;
						// JS 样式渲染与格子绘制使用同一相对坐标矩阵（背景所在坐标系）
						matrices.push();
						matrices.translate(0.5, 0.53125, 0.5);
						matrices.multiply(new Quaternionf().rotationY(MathHelper.RADIANS_PER_DEGREE * -facing.asRotation()));
						matrices.multiply(new Quaternionf().rotationZ(MathHelper.RADIANS_PER_DEGREE * 180.0F));
						matrices.translate((float) block.getXStart() / 16.0F - 0.5F, 0.0F, SIGN_Z_OFFSET);
						renderJSStyleSign(styleScriptId, matrices, vertexConsumers, pos, signIds, new LongAVLTreeSet(entity.getSelectedIds()), entity.getRouteNumbers(), facing, jsBackgroundColor, 0.5F, routeNumberMap);
						matrices.pop();
					} else {
						int unifiedBg = 0;
						for (int i = 0; i < signIds.length; ++i) {
							if (signIds[i] != null && !signIds[i].isEmpty() && cellBackgroundColors[i] != 0) {
								unifiedBg = cellBackgroundColors[i];
								break;
							}
						}
						final int globalBg = unifiedBg != 0 ? unifiedBg : 16777215;
						// 与 MTR 原版 render 一致：对 render 传入的 matrices 做本地坐标变换后再绘制格子
						matrices.push();
						matrices.translate(0.5, 0.53125, 0.5);
						matrices.multiply(new Quaternionf().rotationY(MathHelper.RADIANS_PER_DEGREE * -facing.asRotation()));
						matrices.multiply(new Quaternionf().rotationZ(MathHelper.RADIANS_PER_DEGREE * 180.0F));
						matrices.translate((float) block.getXStart() / 16.0F - 0.5F, 0.0F, SIGN_Z_OFFSET);
						for (int i = 0; i < signIds.length; ++i) {
							if (signIds[i] != null && !isRouteNumberV2(signIds[i])) {
								int cellBg = cellBackgroundColors[i] != 0 ? cellBackgroundColors[i] : 16777215;
								drawSignCRT(matrices, vertexConsumers, pos, signIds[i], 0.5F * (float) i, 0.0F, 0.5F, RenderRailwaySign.getMaxWidth(signIds, i, false), RenderRailwaySign.getMaxWidth(signIds, i, true), new LongAVLTreeSet(entity.getSelectedIds()), entity.getRouteNumbers(), facing, cellBg, (textureId, x, y, size, flipTexture) -> drawTexturedRect(matrices, vertexConsumers, textureId, x, y, size, size, flipTexture, facing), false, signIds, globalBg);
							}
						}
						renderRouteNumberV2Regions(matrices, vertexConsumers, entity, signIds, facing, 0.5F, routeNameByColor, cellBackgroundColors);
						matrices.pop();
					}
				} else {
					Init.LOGGER.warn("CRT Railway Sign render skipped: signIds.length={}, block.length={}", signIds == null ? "null" : signIds.length, block.length);
				}
			}
		}
	}

	/**
	 * 布局牌底板：{@code layout.backgroundColor}，放在半透明层（不写深度）并沿 z 后移 0.003125，
	 * 使底板永远在内容之下，避免深度精度不足时底板挡掉色条/文字（与来源 LIGHT_TRANSLUCENT 底板一致）。
	 */
	private static void drawLayoutBackground(MatrixStack matrices, VertexConsumerProvider vertexConsumers, CRTSignLayout layout, float plateWidth, float plateHeight, Direction facing) {
		final int backgroundColor = layout.backgroundColor | 0xFF000000;
		matrices.push();
		matrices.translate(0.0F, 0.0F, 0.003125F);
		drawTexturedRect(matrices, vertexConsumers, WHITE_TEXTURE, 0.0F, 0.0F, plateWidth, plateHeight, facing, backgroundColor);
		matrices.pop();
	}

	/**
	 * 布局牌内容：把布局绘制类（{@link CRTSignLayoutPainter#bake} / {@link CRTJsLayoutBake#bake}）
	 * 烘焙出的整牌贴图按牌面宽高等比居中绘制。
	 *
	 * <p>不能用 {@code Math.max(1.0F, ...)} 夹取：JS 样式的烘焙尺寸是世界单位（高只有 0.5），
	 * 被抬到 1.0 会让 fitScale 变成 0.5，表现为「内容缩小居中、四周留白」（与来源一致）。</p>
	 */
	private static void drawLayoutPlate(MatrixStack matrices, VertexConsumerProvider vertexConsumers, CRTSignLayout layout, JSSignTextureBaker.Baked baked, float plateWidth, float plateHeight, Direction facing) {
		drawLayoutBackground(matrices, vertexConsumers, layout, plateWidth, plateHeight, facing);
		final float designWidth = Math.max(1.0E-4F, baked.width);
		final float designHeight = Math.max(1.0E-4F, baked.height);
		final float fitScale = Math.min(plateWidth / designWidth, plateHeight / designHeight);
		final float drawWidth = designWidth * fitScale;
		final float drawHeight = designHeight * fitScale;
		final float drawX = (plateWidth - drawWidth) / 2.0F;
		final float drawY = (plateHeight - drawHeight) / 2.0F;
		drawTexturedRect(matrices, vertexConsumers, baked.identifier, drawX, drawY, drawWidth, drawHeight, 0.0F, 0.0F, 1.0F, 1.0F, facing, -1);
	}

	/**
	 * 每块牌只打一次的牌面状态日志。
	 *
	 * <p>「黑框白底、什么都没有」有太多可能原因（布局没解析出来 / 元素类型不认识 /
	 * MTR 数据为空 / 贴图缺失），逐个猜效率太低。这里把牌面的关键状态一次性打出来，
	 * 拿到日志就能直接判断是哪一环出了问题。</p>
	 */
	private static void logSignState(BlockPos pos, String signLayoutJson, CRTSignLayout layout,
			@Nullable JSSignTextureBaker.Baked baked, boolean bakedOk) {
		if (!REPORTED_SIGN_STATES.add(pos.toShortString())) {
			return;
		}
		int elements = 0;
		int rows = 0;
		if (layout != null) {
			rows = layout.rows.size();
			for (final CRTSignLayout.Row row : layout.rows) {
				elements += row.elements.size();
			}
		}
		// 纯色底板 = 烘焙成功但画面上除底色外没有任何像素（元素被丢弃 / 文字为空 / 贴图缺失）
		final boolean flat = baked != null && layout != null && baked.isFlatColor(layout.backgroundColor);
		Init.LOGGER.info("CRT sign state at {}: layoutJsonLength={} rows={} elements={} jsStyle={} baked={} flat={} plate={}x{} bg=#{}",
				pos.toShortString(),
				signLayoutJson == null ? -1 : signLayoutJson.length(),
				rows,
				elements,
				layout != null && layout.jsStyleId != null ? layout.jsStyleId : "-",
				bakedOk ? "ok" : "FAILED",
				flat,
				baked != null ? (int) baked.width : 0,
				baked != null ? (int) baked.height : 0,
				layout != null ? String.format("%06X", layout.backgroundColor & 0xFFFFFF) : "-");
	}

	/** 牌上没有布局数据（存档里没有 {@code crt_sign_layout}）时告警。 */
	private static void logNoLayout(BlockPos pos, String[] signIds) {
		if (!BAKE_FAILURES.add("nolayout:" + pos.toShortString())) {
			return;
		}
		final StringBuilder ids = new StringBuilder();
		if (signIds != null) {
			for (final String id : signIds) {
				if (ids.length() > 0) {
					ids.append(", ");
				}
				ids.append(id == null || id.isEmpty() ? "<empty>" : id);
			}
		}
		Init.LOGGER.warn("CRT sign at {} has NO layout data (crt_sign_layout missing or unparsable); cell signIds=[{}]. "
				+ "The sign renders as an empty placeholder plate. Re-open it in the CRT sign editor, add content and save again.",
				pos.toShortString(), ids);
	}

	/**
	 * 「未设置内容」占位牌面：浅灰底 + 深灰描边。
	 *
	 * <p>一块刚放下、还没用编辑器设计过的导视牌，在世界里本来只是深灰框子。
	 * 用户分不清「还没设置内容」和「渲染坏了」，所以这里给一个明确的占位底板。</p>
	 *
	 * <p>要点：底板沿 z 后移 0.003125（与 {@link #drawLayoutBackground} 一致），
	 * 保证牌面模型和内容之间的深度关系稳定。</p>
	 */
	private static void drawEmptySignPlaceholder(MatrixStack matrices, VertexConsumerProvider vertexConsumers,
			BlockRailwaySign block, int cellCount, Direction facing) {
		final float width = 0.5F * Math.max(1, cellCount);
		final float height = 0.5F;
		final int placeholderBackground = 0xFFE3E7EC;
		final int placeholderBorder = 0xFF6B7280;
		matrices.push();
		matrices.translate(0.5, 0.53125, 0.5);
		matrices.multiply(new Quaternionf().rotationY(MathHelper.RADIANS_PER_DEGREE * -facing.asRotation()));
		matrices.multiply(new Quaternionf().rotationZ(MathHelper.RADIANS_PER_DEGREE * 180.0F));
		matrices.translate((float) block.getXStart() / 16.0F - 0.5F, 0.0F, SIGN_Z_OFFSET);
		// 底板（z 后移，保证内容画在它前面）
		matrices.push();
		matrices.translate(0.0F, 0.0F, 0.003125F);
		drawTexturedRect(matrices, vertexConsumers, WHITE_TEXTURE, 0.0F, 0.0F, width, height, 0.0F, 0.0F, 1.0F, 1.0F, facing, placeholderBackground, 15728880);
		// 描边（4 条细矩形）
		final float border = 0.025F;
		drawTexturedRect(matrices, vertexConsumers, WHITE_TEXTURE, 0.0F, 0.0F, width, border, 0.0F, 0.0F, 1.0F, 1.0F, facing, placeholderBorder, 15728880);
		drawTexturedRect(matrices, vertexConsumers, WHITE_TEXTURE, 0.0F, height - border, width, border, 0.0F, 0.0F, 1.0F, 1.0F, facing, placeholderBorder, 15728880);
		drawTexturedRect(matrices, vertexConsumers, WHITE_TEXTURE, 0.0F, 0.0F, border, height, 0.0F, 0.0F, 1.0F, 1.0F, facing, placeholderBorder, 15728880);
		drawTexturedRect(matrices, vertexConsumers, WHITE_TEXTURE, width - border, 0.0F, border, height, 0.0F, 0.0F, 1.0F, 1.0F, facing, placeholderBorder, 15728880);
		matrices.pop();
		matrices.pop();
	}

	/**
	 * 布局烘焙失败时打一条日志（每个坐标只打一次，避免刷屏）。
	 *
	 * <p>这块牌此时既没有布局贴图、也没有 legacy 格子内容（signIds 为空），
	 * 世界里就是一块空牌面——必须让日志能指出原因。</p>
	 */
	private static void logBakeFailure(BlockPos pos, String signLayoutJson) {
		if (!BAKE_FAILURES.add(pos.toShortString())) {
			return;
		}
		Init.LOGGER.warn("CRT sign layout bake failed at {} (layout json length={}). "
				+ "The sign will render empty. Check the 'Font [...]' lines and 'Sign texture bake' warnings above.",
				pos.toShortString(), signLayoutJson == null ? -1 : signLayoutJson.length());
	}

	/** 用传入的 matrices（render 传入，已相对变换）和 vertexConsumers 绘制矩形。调用方负责 push/pop。 */
	private static void drawTexturedRect(MatrixStack matrices, VertexConsumerProvider vertexConsumers, Identifier textureId, float x, float y, float w, float h, boolean flip, Direction facing) {
		drawTexturedRect(matrices, vertexConsumers, textureId, x, y, w, h,
				flip ? 1.0F : 0.0F, 0.0F, flip ? 0.0F : 1.0F, 1.0F, facing, -1, 15728880);
	}

	private static void drawTexturedRect(MatrixStack matrices, VertexConsumerProvider vertexConsumers, Identifier textureId, float x, float y, float w, float h, Direction facing, int color) {
		drawTexturedRect(matrices, vertexConsumers, textureId, x, y, w, h, 0.0F, 0.0F, 1.0F, 1.0F, facing, color, 15728880);
	}

	private static void drawTexturedRect(MatrixStack matrices, VertexConsumerProvider vertexConsumers, Identifier textureId, float x, float y, float w, float h, float u1, float v1, float u2, float v2, Direction facing, int color) {
		drawTexturedRect(matrices, vertexConsumers, textureId, x, y, w, h, u1, v1, u2, v2, facing, color, 15728880);
	}

	/**
	 * 绘制带 UV 的矩形。
	 *
	 * <p><b>渲染层必须是「实体顶点格式」的层，例如
	 * {@link RenderLayer#getEntityTranslucent(Identifier)}。</b></p>
	 *
	 * <p>原因：{@link IDrawing#drawTexture} 写出的是实体格式顶点
	 * （position + color + uv + overlay + light + normal 六个元素；javap 可验证它会调用
	 * {@code overlay(OverlayTexture.DEFAULT_UV)} 与 {@code normal(Matrix3f,…)}）。
	 * 而 {@code MoreRenderLayers.getLight(texture, boolean)} 实际返回的是
	 * {@code RenderLayer.getBeaconBeam(texture, useMipmaps=boolean)}
	 * —— 信标光柱层：方块顶点格式、{@code writeMaskState(COLOR_MASK)}（不写深度）、
	 * 关背面剔除。顶点格式与 {@code IDrawing} 的输出不匹配，
	 * 且会把白底板画成不透明的死白、破坏底板与内容的深度关系。</p>
	 *
	 * <p>本工程其它渲染器（{@code RenderCRTStationName1/2}、{@code RenderRoadNameBlock} 等）
	 * 一直用原版 {@code getEntityTranslucent} + {@code IDrawing.drawTexture}，在任何客户端上都是正常的。</p>
	 */
	private static void drawTexturedRect(MatrixStack matrices, VertexConsumerProvider vertexConsumers, Identifier textureId, float x, float y, float w, float h, float u1, float v1, float u2, float v2, Direction facing, int color, int light) {
		final RenderLayer renderLayer = RenderLayer.getEntityTranslucent(textureId);
		final VertexConsumer vertexConsumer = vertexConsumers.getBuffer(renderLayer);
		IDrawing.drawTexture(matrices, vertexConsumer, x, y, w, h, u1, v1, u2, v2, facing, color, light);
	}

	public static void drawSignCRT(MatrixStack matrices, VertexConsumerProvider vertexConsumers, BlockPos pos, String signId, float x, float y, float size, float maxWidthLeft, float maxWidthRight, LongAVLTreeSet selectedIds, String[] routeNumbers, Direction facing, int backgroundColor, RenderRailwaySign.DrawTexture drawTexture, boolean transparentBlack, String[] signIds, int globalBgColor) {
		CustomResources.CustomSign sign = RenderRailwaySign.getSign(signId);
		if (sign != null) {
			boolean isExit = signId.equals("exit_letter") || signId.equals("exit_letter_flipped");
			boolean isLine = signId.equals("line") || signId.equals("line_flipped");
			boolean isPlatform = signId.equals("platform") || signId.equals("platform_flipped");
			// 统一使用 render 传入的相对坐标矩阵 + vertexConsumers 同步绘制，避免绝对坐标 SMT 在 Immediate 下错位。
			if (!isExit && !isLine && !isPlatform) {
				if (!sign.hasCustomText()) {
					RenderRailwaySign.drawSign(matrices, vertexConsumers, null, MinecraftClient.getInstance().textRenderer, pos, signId, x, y, size, maxWidthLeft, maxWidthRight, selectedIds, facing, transparentBlack ? -16777216 : backgroundColor | -16777216, drawTexture);
				} else {
					boolean flipCustomText = sign.flipCustomText;
					boolean isSmall = sign.small;
					boolean isStation = signId.equals("station") || signId.equals("station_flipped");
					boolean isStationNameCRT = signId.equals("crt_station_name");
					boolean isRouteNumber = signId.equals("crt_route_number") || signId.equals("crt_route_number_flipped");
					boolean isJSSign = signId.startsWith("crt_js_");
					if (isJSSign) {
						renderJSSign(signId, matrices, vertexConsumers, pos, signIds, selectedIds, routeNumbers, facing, backgroundColor, x, size, flipCustomText, transparentBlack, y);
					} else {
						SignTextStyleConfig.SignTextStyle style = SignTextStyleConfig.get(signId);
						if (style == null && signId.endsWith("_flipped")) {
							style = SignTextStyleConfig.get(signId.substring(0, signId.length() - "_flipped".length()));
						}

						String signText = resolveSignText(signId, sign, selectedIds, routeNumbers, isStation || isStationNameCRT, isRouteNumber);
						if (transparentBlack) {
							renderCustomTextCRT(signText, matrices, vertexConsumers, facing, size, x, false, size, 0, isRouteNumber ? getNumberFontType(signText) : FONT_TYPE, isRouteNumber, true, false, (SignTextStyleConfig.SignTextStyle) null, false, 1.0F, TEXT_COLOR, y, 0.0F);
						} else {
							if (!isStation && !isRouteNumber && !isStationNameCRT) {
								float signSize = (sign.small ? 0.75F : 1.0F) * size;
								float margin = (size - signSize) / 2.0F;
								drawTexture.drawTexture(sign.textureId, x + margin, y + margin, signSize, sign.flipTexture);
							}

							float fixedMargin = size * 0.25F / 2.0F;
							float start;
							float maxWidth;
							if (!isRouteNumber && !isStationNameCRT) {
								maxWidth = Math.max(0.0F, (flipCustomText ? maxWidthLeft : maxWidthRight) * size - fixedMargin * (float) (isSmall ? 1 : 2));
								start = flipCustomText ? x - (isSmall ? 0.0F : fixedMargin) : x + size + (isSmall ? 0.0F : fixedMargin);
							} else {
								maxWidth = size;
								start = x;
							}

							renderCustomTextCRT(signText, matrices, vertexConsumers, facing, size, start, flipCustomText, maxWidth, globalBgColor, isRouteNumber ? getNumberFontType(signText) : FONT_TYPE, isRouteNumber, isRouteNumber || isStationNameCRT, isRouteNumber, style, false, 1.0F, (Color) null);
						}
					}
				}
			} else {
				RenderRailwaySign.drawSign(matrices, vertexConsumers, null, MinecraftClient.getInstance().textRenderer, pos, signId, x, y, size, maxWidthLeft, maxWidthRight, selectedIds, facing, transparentBlack ? -16777216 : backgroundColor | -16777216, drawTexture);
			}
		}
	}

	private static String resolveSignText(String signId, CustomResources.CustomSign sign, LongAVLTreeSet selectedIds, String[] routeNumbers, boolean isStation, boolean isRouteNumber) {
		if (signId != null && (signId.equals("nanbin_custom_text") || signId.equals("nanbin_custom_text_flipped"))) {
			String customText = JSSignEngine.readCustomText(selectedIds);
			if (!customText.isEmpty()) {
				return customText;
			}
		}

		if (isStation) {
			return selectedIds.longStream().filter(ClientData.DATA_CACHE.stationIdMap::containsKey).sorted().mapToObj(stationId -> {
				final Station station = ClientData.DATA_CACHE.stationIdMap.get(stationId);
				return station == null ? "" : station.name;
			}).collect(Collectors.joining("|"));
		} else {
			return isRouteNumber ? String.join("/", routeNumbers) : (sign.customText == null ? "" : sign.customText);
		}
	}

	private static void renderCustomTextCRT(String signText, MatrixStack matrices, VertexConsumerProvider vertexConsumers, Direction facing, float size, float start, boolean flipCustomText, float maxWidth, int backgroundColor, FontType fontType, boolean forceFullSizeLines, boolean centerInCell, boolean forceWhiteBackground, @Nullable SignTextStyleConfig.SignTextStyle style, boolean drawBackground, float cjkScale, @Nullable Color forcedTextColor) {
		renderCustomTextCRT(signText, matrices, vertexConsumers, facing, size, start, flipCustomText, maxWidth, backgroundColor, fontType, forceFullSizeLines, centerInCell, forceWhiteBackground, style, drawBackground, cjkScale, forcedTextColor, 0.0F, 0.0F);
	}

	private static void renderCustomTextCRT(String signText, MatrixStack matrices, VertexConsumerProvider vertexConsumers, Direction facing, float size, float start, boolean flipCustomText, float maxWidth, int backgroundColor, FontType fontType, boolean forceFullSizeLines, boolean centerInCell, boolean forceWhiteBackground, @Nullable SignTextStyleConfig.SignTextStyle style, boolean drawBackground, float cjkScale, @Nullable Color forcedTextColor, float yOffset, float centerWidth) {
		if (!(maxWidth <= 0.0F)) {
			int textBackgroundColor = !forceWhiteBackground ? backgroundColor | -16777216 : -1;
			Color textColor = forcedTextColor != null ? forcedTextColor : (style != null && style.hasColor() ? new Color(style.textColor) : (isLightBackground(textBackgroundColor) ? TEXT_COLOR : new Color(255, 255, 255)));
			float sizeMult = style != null ? style.textSize : 1.0F;
			boolean bold = style != null && style.textBold;
			FontType renderFontType = bold ? FontType.SOURCE_HAN_BOLD : fontType;
			List<CustomFontTextureCache.FittedTextTexture> fittedLines = new ArrayList<>();
			List<Integer> linePaddings = new ArrayList<>();
			List<Integer> lineRaises = new ArrayList<>();
			int totalGlyphHeight = 0;
			int maxPxWidth = 0;
			int maxPadding = 0;

			for (String line : signText.split("\\|")) {
				if (!line.isEmpty()) {
					boolean cjk = containsCJK(line);
					int lineFontSize = !cjk && !forceFullSizeLines ? Math.round(44.0F) : Math.round(88.0F * cjkScale);
					CustomFontTextureCache.FittedTextTexture fitted = CustomFontTextureCache.instance.getFittedTextTexture(line, renderFontType, lineFontSize, textColor, bold);
					if (fitted.width <= 0 || fitted.height <= 0) {
						return;
					}

					int padding = Math.max(2, Math.round((float) lineFontSize * 0.08F));
					fittedLines.add(fitted);
					linePaddings.add(padding);
					lineRaises.add(!cjk && !forceFullSizeLines ? Math.round((float) lineFontSize * 0.7F) : 0);
					totalGlyphHeight += Math.max(1, fitted.height - padding * 2);
					maxPxWidth = Math.max(maxPxWidth, fitted.width);
					maxPadding = Math.max(maxPadding, padding);
				}
			}

			if (!fittedLines.isEmpty()) {
				int lineGapPx = Math.round(0.0F);
				totalGlyphHeight += lineGapPx * (fittedLines.size() - 1);
				float pixelToWorld = size / (float) totalGlyphHeight;
				float blockWidth = (float) maxPxWidth * pixelToWorld;
				float blockHeight = (float) totalGlyphHeight * pixelToWorld;
				float fitScale = Math.min(1.0F, maxWidth / blockWidth);
				float scaleY;
				float scaleX;
				if (centerInCell) {
					scaleY = sizeMult;
					scaleX = Math.min(sizeMult, maxWidth / blockWidth);
				} else {
					scaleY = fitScale * sizeMult;
					scaleX = fitScale * sizeMult;
				}

				float width = blockWidth * scaleX;
				float height = blockHeight * scaleY;
				float x1;
				if (centerInCell) {
					float glyphWidth = (float) Math.max(1, maxPxWidth - maxPadding * 2) * pixelToWorld * scaleX;
					x1 = start + (centerWidth > 0.0F ? (centerWidth - glyphWidth) / 2.0F : (size - glyphWidth) / 2.0F);
				} else {
					x1 = flipCustomText ? start - width : start;
				}

				float firstRaise = lineRaises.isEmpty() ? 0.0F : (float) (Integer) lineRaises.get(0) * pixelToWorld * scaleY;
				float y1 = yOffset + (size - height) / 2.0F + firstRaise / 2.0F;
				if (drawBackground) {
					float backgroundX = centerInCell ? start : x1;
					float backgroundY = centerInCell ? yOffset : y1;
					float backgroundW = centerInCell ? (centerWidth > 0.0F ? centerWidth : size) : width;
					float backgroundH = centerInCell ? size : height;
					drawTexturedRect(matrices, vertexConsumers, WHITE_TEXTURE, backgroundX, backgroundY, backgroundW, backgroundH, facing, textBackgroundColor);
				}

				float lineY = y1;

				for (int i = 0; i < fittedLines.size(); ++i) {
					CustomFontTextureCache.FittedTextTexture lineTexture = fittedLines.get(i);
					int padding = linePaddings.get(i);
					int raise = lineRaises.get(i);
					float lineW = (float) lineTexture.width * pixelToWorld * scaleX;
					float lineH = (float) lineTexture.height * pixelToWorld * scaleY;
					float lineX;
					if (centerInCell) {
						float lineGlyphWidth = (float) Math.max(1, lineTexture.width - padding * 2) * pixelToWorld * scaleX;
						float lineCenterX = start + (centerWidth > 0.0F ? (centerWidth - lineGlyphWidth) / 2.0F : (size - lineGlyphWidth) / 2.0F);
						lineX = lineCenterX - (float) padding * pixelToWorld * scaleX;
					} else {
						lineX = flipCustomText ? start - lineW + (float) padding * pixelToWorld * scaleX : x1 - (float) padding * pixelToWorld * scaleX;
					}

					float finalLineY = lineY - (float) (padding + raise) * pixelToWorld * scaleY;
					float glyphLineHeight = (float) Math.max(1, lineTexture.height - padding * 2) * pixelToWorld * scaleY;
					drawTexturedRect(matrices, vertexConsumers, lineTexture.identifier, lineX, finalLineY, lineW, lineH, facing, -1);
					lineY += glyphLineHeight + (float) lineGapPx * pixelToWorld * scaleY;
				}

			}
		}
	}
	private static boolean containsCJK(String text) {
		for (int i = 0; i < text.length(); ++i) {
			UnicodeScript script = UnicodeScript.of(text.charAt(i));
			if (script == UnicodeScript.HAN) {
				return true;
			}
		}

		return false;
	}

	private static boolean isLightBackground(int argbColor) {
		int r = argbColor >> 16 & 255;
		int g = argbColor >> 8 & 255;
		int b = argbColor & 255;
		return (r * 299 + g * 587 + b * 114) / 1000 > 128;
	}

	public static float measureTextWidth(String text, float boxHeight) {
		if (text != null && !text.isEmpty() && !(boxHeight <= 0.0F)) {
			int totalGlyphHeight = 0;
			int maxPxWidth = 0;
			int lineCount = 0;

			for (String line : text.split("\\|")) {
				if (!line.isEmpty()) {
					boolean cjk = containsCJK(line);
					int lineFontSize = cjk ? Math.round(88.0F) : Math.round(44.0F);
					CustomFontTextureCache.FittedTextTexture fitted = CustomFontTextureCache.instance.getFittedTextTexture(line, FONT_TYPE, lineFontSize, TEXT_COLOR);
					if (fitted.width > 0 && fitted.height > 0) {
						int padding = Math.max(2, Math.round((float) lineFontSize * 0.08F));
						totalGlyphHeight += Math.max(1, fitted.height - padding * 2);
						maxPxWidth = Math.max(maxPxWidth, fitted.width);
						++lineCount;
					}
				}
			}

			if (lineCount != 0 && maxPxWidth > 0) {
				int lineGapPx = Math.round(0.0F);
				totalGlyphHeight += lineGapPx * (lineCount - 1);
				float pixelToWorld = boxHeight / (float) totalGlyphHeight;
				return (float) maxPxWidth * pixelToWorld;
			} else {
				return 0.0F;
			}
		} else {
			return 0.0F;
		}
	}

	public static boolean isRouteNumberV2(String signId) {
		return "crt_route_name".equals(signId) || "crt_route_name_flipped".equals(signId);
	}

	private static String deriveNumberFromName(@Nullable String rawName) {
		if (rawName != null && !rawName.isEmpty()) {
			int hideIdx = rawName.indexOf("||");
			String visible = hideIdx >= 0 ? rawName.substring(0, hideIdx) : rawName;
			int sepIdx = visible.indexOf(124);
			String primary = sepIdx >= 0 ? visible.substring(0, sepIdx) : visible;
			return primary.trim();
		} else {
			return "";
		}
	}

	private static String stripNumberFromName(@Nullable String rawName, String number) {
		if (rawName != null && !rawName.isEmpty()) {
			int hideIdx = rawName.indexOf("||");
			String visible = hideIdx >= 0 ? rawName.substring(0, hideIdx) : rawName;
			String[] numberSegments = number != null && !number.isEmpty() ? number.split("\\|") : new String[0];
			String[] nameSegments = visible.split("\\|");
			StringBuilder sb = new StringBuilder();
			for (String nameSegment : nameSegments) {
				String trimmed = nameSegment.trim();
				boolean matches = false;
				for (String numberSegment : numberSegments) {
					if (!numberSegment.isEmpty() && trimmed.contains(numberSegment)) {
						matches = true;
						break;
					}
				}
				if (!matches) {
					if (sb.length() > 0) {
						sb.append("|");
					}
					sb.append(trimmed);
				}
			}
			return sb.toString();
		} else {
			return "";
		}
	}

	private static void renderRouteNumberV2Regions(MatrixStack matrices, VertexConsumerProvider vertexConsumers, BlockCRTRailwaySign.BlockEntityCRTRailwaySign entity, String[] signIds, Direction facing, float size, Map<Long, String> routeNameByColor, int[] cellBackgroundColors) {
		for (int i = 0; i < signIds.length; ++i) {
			if (signIds[i] != null && isRouteNumberV2(signIds[i])) {
				int start;
				for (start = i; start > 0 && signIds[start - 1] != null && signIds[start - 1].equals(signIds[i]); --start) {
				}

				int v2End;
				for (v2End = i; v2End < signIds.length - 1 && signIds[v2End + 1] != null && signIds[v2End + 1].equals(signIds[i]); ++v2End) {
				}

				boolean regionFlipped = "crt_route_name_flipped".equals(signIds[start]);
				long[] colors = null;

				for (int c = start; c <= v2End && colors == null; ++c) {
					long[] cellColors = entity.getCellColors(c);
					if (cellColors != null && cellColors.length > 0) {
						colors = cellColors;
					}
				}

				if (colors == null) {
					colors = entity.getSelectedIds().stream().filter((color) -> color > 0L && routeNameByColor.containsKey(color)).mapToLong(Long::longValue).toArray();
				}

				if (colors.length == 0) {
					i = v2End;
				} else {
					int extraBlanks = Math.max(0, colors.length - (v2End - start + 1));
					int regionStart = start;
					int end = v2End;

					for (int c = v2End + 1; c < signIds.length && c <= v2End + extraBlanks; end = c++) {
						String nextSignId = signIds[c];
						if (nextSignId != null && !nextSignId.isEmpty()) {
							break;
						}
					}

					if (regionFlipped) {
						int rightAbsorbed = end - v2End;

						for (int c = start - 1; c >= 0 && c >= start - (extraBlanks - rightAbsorbed); regionStart = c--) {
							String nextSignId = signIds[c];
							if (nextSignId != null && !nextSignId.isEmpty()) {
								break;
							}
						}
					}

					for (int cell = regionStart; cell <= end; ++cell) {
						int cellBg = cellBackgroundColors[cell] != 0 ? cellBackgroundColors[cell] : 16777215;
						renderRouteNumberV2Cell(matrices, vertexConsumers, signIds, cell, regionStart, end, colors, routeNameByColor, entity, facing, size, cellBg, regionFlipped);
					}

					i = end;
				}
			}
		}

	}

	private static void renderRouteNumberV2Cell(MatrixStack matrices, VertexConsumerProvider vertexConsumers, String[] signIds, int cellIndex, int regionStart, int regionEnd, long[] colors, Map<Long, String> routeNameByColor, BlockCRTRailwaySign.BlockEntityCRTRailwaySign entity, Direction facing, float size, int backgroundColor, boolean regionFlipped) {
		String cellSignId = signIds[cellIndex];
		boolean flipped = "crt_route_name_flipped".equals(cellSignId) || (cellSignId == null || cellSignId.isEmpty()) && regionFlipped;
		int shownRoutes = Math.min(regionEnd - regionStart + 1, colors.length);
		int routeIndex = flipped ? regionEnd - cellIndex : cellIndex - regionStart;
		if (routeIndex < shownRoutes) {
			long routeColorLong = colors[routeIndex];
			int routeColor = (int) routeColorLong | -16777216;
			String routeName = routeNameByColor.get(routeColorLong);
			String number = entity.getRouteNumber(routeColorLong);
			if (number.isEmpty()) {
				number = deriveNumberFromName(routeName);
			}

			String text = stripNumberFromName(routeName, number);
			boolean isTextCell = flipped ? cellIndex == regionEnd - shownRoutes + 1 : cellIndex == regionStart + shownRoutes - 1;
			float cellX = (float) cellIndex * size;
			if (flipped) {
				renderRouteNumberV2CellFlip(matrices, vertexConsumers, signIds, cellIndex, facing, size, cellX, routeColor, number, text, isTextCell, backgroundColor);
			} else {
				renderRouteNumberV2CellNormal(matrices, vertexConsumers, signIds, cellIndex, facing, size, cellX, routeColor, number, text, isTextCell, backgroundColor);
			}

		}
	}

	private static void renderRouteNumberV2CellNormal(MatrixStack matrices, VertexConsumerProvider vertexConsumers, String[] signIds, int cellIndex, Direction facing, float size, float cellX, int routeColor, String number, String text, boolean isLast, int backgroundColor) {
		float m1Y = 0.2F * size;
		float m1W = 0.3F * size;
		float m1H = 0.8F * size;
		drawSolidRect(matrices, vertexConsumers, facing, cellX, m1Y, m1W, m1H, routeColor);
		boolean hasNumber = !number.isEmpty();
		if (hasNumber) {
			drawNumberBlock(matrices, vertexConsumers, facing, cellX + 0.3F * size, 0.0F, 0.7F * size, 1.0F * size, number);
		}

		if (isLast && !text.isEmpty()) {
			float textStart = cellX + (hasNumber ? 1.0F : 0.4F) * size;
			SignTextStyleConfig.SignTextStyle style = SignTextStyleConfig.get(signIds[cellIndex]);
			renderCustomTextCRT(text, matrices, vertexConsumers, facing, size, textStart, false, 100.0F, backgroundColor, FontType.SOURCE_HAN_REGULAR, false, false, false, style, false, 0.8F, (Color) null);
		}

	}

	private static void renderRouteNumberV2CellFlip(MatrixStack matrices, VertexConsumerProvider vertexConsumers, String[] signIds, int cellIndex, Direction facing, float size, float cellX, int routeColor, String number, String text, boolean isTextCell, int backgroundColor) {
		float m1X = cellX + 0.7F * size;
		float m1Y = 0.2F * size;
		float m1W = 0.3F * size;
		float m1H = 0.8F * size;
		drawSolidRect(matrices, vertexConsumers, facing, m1X, m1Y, m1W, m1H, routeColor);
		boolean hasNumber = !number.isEmpty();
		if (hasNumber) {
			drawNumberBlock(matrices, vertexConsumers, facing, cellX, 0.0F, 0.7F * size, size, number);
		}

		if (isTextCell && !text.isEmpty()) {
			float textStart = cellX + (hasNumber ? 0.0F : 0.7F) * size;
			SignTextStyleConfig.SignTextStyle style = SignTextStyleConfig.get(signIds[cellIndex]);
			if (style == null) {
				style = SignTextStyleConfig.get("crt_route_name");
			}

			renderCustomTextCRT(text, matrices, vertexConsumers, facing, size, textStart, true, 100.0F, backgroundColor, FontType.SOURCE_HAN_REGULAR, false, false, false, style, false, 0.8F, (Color) null);
		}

	}

	private static void drawNumberBlock(MatrixStack matrices, VertexConsumerProvider vertexConsumers, Direction facing, float x, float y, float w, float h, String number) {
		drawSolidRect(matrices, vertexConsumers, facing, x, y, w, h, -1);
		drawNumberInBox(matrices, vertexConsumers, facing, x, y, w, h, number);
	}

	private static void drawSolidRect(MatrixStack matrices, VertexConsumerProvider vertexConsumers, Direction facing, float x, float y, float width, float height, int color) {
		drawTexturedRect(matrices, vertexConsumers, WHITE_TEXTURE, x, y, width, height, facing, color);
	}

	private static FontType getNumberFontType(String text) {
		return FontRenderUtils.isNumeric(text) ? FontType.SOURCE_SANS_SEMIBOLD : FONT_TYPE;
	}

	private static void drawNumberInBox(MatrixStack matrices, VertexConsumerProvider vertexConsumers, Direction facing, float boxX, float boxY, float boxW, float boxH, String number) {
		if (!number.isEmpty()) {
			CustomFontTextureCache.FittedTextTexture fitted = CustomFontTextureCache.instance.getFittedTextTexture(number, getNumberFontType(number), 88, new Color(0, 0, 0));
			if (fitted.width > 0 && fitted.height > 0) {
				int padding = Math.max(1, Math.round(1.76F));
				float glyphW = (float) Math.max(1, fitted.width - padding * 2);
				float glyphH = (float) Math.max(1, fitted.height - padding * 2);
				float boost = FontRenderUtils.isNumeric(number) ? 1.35F : 1.0F;
				float scale = Math.min(boxH / glyphH, boxW / glyphW) * boost;
				float textW = (float) fitted.width * scale;
				float textH = (float) fitted.height * scale;
				float textX = boxX + (boxW - textW) / 2.0F;
				float textY = boxY + (boxH - textH) / 2.0F;
				drawTexturedRect(matrices, vertexConsumers, fitted.identifier, textX, textY, textW, textH, facing, -1);
			}
		}
	}

	private static void renderJSStyleSign(String scriptId, MatrixStack matrices, VertexConsumerProvider vertexConsumers, BlockPos pos, String[] signIds, LongAVLTreeSet selectedIds, String[] routeNumbers, Direction facing, int backgroundColor, float cellSize, Map<Long, String> routeNumberMap) {
		renderJSStyleLine(scriptId, matrices, vertexConsumers, pos, signIds, selectedIds, routeNumbers, facing, backgroundColor, cellSize, 0.0F, 0.0F, false, routeNumberMap);
	}

	public static void renderJSStyleLine(String scriptId, MatrixStack matrices, VertexConsumerProvider vertexConsumers, BlockPos pos, String[] lineIds, LongAVLTreeSet selectedIds, String[] routeNumbers, Direction facing, int backgroundColor, float cellSize, float startX, float startY, boolean transparentBlack, Map<Long, String> routeNumberMap) {
		renderJSStyleLine(scriptId, matrices, vertexConsumers, pos, lineIds, selectedIds, routeNumbers, facing, backgroundColor, cellSize, startX, startY, transparentBlack, routeNumberMap, 0.0F);
	}

	/** widthOverride &gt; 0 时覆盖 ctx.getWidth()/api.getWidth()：墙挂牌每格 1.0 宽而内容高只有 0.5，不能再用格数×格高推算。 */
	public static void renderJSStyleLine(String scriptId, MatrixStack matrices, VertexConsumerProvider vertexConsumers, BlockPos pos, String[] lineIds, LongAVLTreeSet selectedIds, String[] routeNumbers, Direction facing, int backgroundColor, float cellSize, float startX, float startY, boolean transparentBlack, Map<Long, String> routeNumberMap, float widthOverride) {
		renderJSStyleLine(scriptId, matrices, vertexConsumers, pos, lineIds, selectedIds, routeNumbers, facing, backgroundColor, cellSize, startX, startY, transparentBlack, routeNumberMap, widthOverride, GraphicsHolder.getDefaultLight());
	}

	/**
	 * 整牌 JS 样式的预烘焙渲染（来源 RenderCRTRailwaySign#renderJSStyleLine 15 参重载）。
	 *
	 * <p>脚本只负责产出元素，{@link JSSignTextureBaker} 把一帧元素按绘制顺序合成成
	 * <b>一张整牌贴图</b>，牌面只画这一张贴图：</p>
	 * <ul>
	 *   <li>内容不变时直接复用贴图（{@link #buildJSContentKey} 指纹命中），不必每帧重复跑脚本；</li>
	 *   <li>元素之间不会因为逐元素批次/深度问题丢失；</li>
	 *   <li>画布模式（{@link JSDrawSink#current()} 非空，编辑器预览/嵌套烘焙）下不能贴动态纹理
	 *       （画布只认资源包里的 PNG），因此直接让脚本画进当前画布；</li>
	 *   <li>烘焙失败（元素里有取不到像素的贴图时烘焙器返回 null）→ 回退到逐元素实时绘制。</li>
	 * </ul>
	 *
	 * @param light 牌面内容使用的光照；墙挂牌 2 传世界光照即可不再自发光
	 */
	public static void renderJSStyleLine(String scriptId, MatrixStack matrices, VertexConsumerProvider vertexConsumers, BlockPos pos, String[] lineIds, LongAVLTreeSet selectedIds, String[] routeNumbers, Direction facing, int backgroundColor, float cellSize, float startX, float startY, boolean transparentBlack, Map<Long, String> routeNumberMap, float widthOverride, int light) {
		refreshJSCache();
		final String signKey = scriptId + "_" + pos.getX() + "_" + pos.getY() + "_" + pos.getZ() + "_" + startX + "_" + startY + "_" + facing;
		final float width = widthOverride > 0.0F ? widthOverride : lineIds.length * cellSize;

		// 画布模式：脚本直接画进当前 JSDrawSink（动态烘焙贴图无法被画布回读，不能再套一层 bake）
		final JSDrawSink sink = JSDrawSink.current();
		if (sink != null) {
			JSSignEngine.render(scriptId, signKey,
					new JSDrawContext(null, null, facing, startX, startY, cellSize, lineIds.length, transparentBlack, backgroundColor, width),
					new JSSignEngine.JSSignAPI(new JSSignEngine.JSSignContext(lineIds, 0, selectedIds, routeNumbers, backgroundColor, cellSize, signKey, pos, routeNumberMap, width), scriptId));
			return;
		}

		final long contentKey = buildJSContentKey(lineIds, selectedIds, routeNumbers, backgroundColor, cellSize, transparentBlack, width);
		// 先让脚本产出元素，再把元素按顺序烘焙成一张整牌贴图，牌面只画这一张
		JSSignTextureBaker.Baked baked = null;
		try {
			baked = JSSignTextureBaker.bake(signKey, contentKey, startX, startY, width, cellSize, () -> JSSignEngine.render(scriptId, signKey,
					new JSDrawContext(matrices, vertexConsumers, facing, startX, startY, cellSize, lineIds.length, transparentBlack, backgroundColor, width),
					new JSSignEngine.JSSignAPI(new JSSignEngine.JSSignContext(lineIds, 0, selectedIds, routeNumbers, backgroundColor, cellSize, signKey, pos, routeNumberMap, width), scriptId)));
		} catch (Throwable e) {
			Init.LOGGER.warn("JS style sign bake failed at {}, falling back to per-element rendering", pos.toShortString(), e);
		}
		if (baked != null && matrices != null && vertexConsumers != null) {
			drawTexturedRect(matrices, vertexConsumers, baked.identifier, startX, startY, width, cellSize, 0.0F, 0.0F, 1.0F, 1.0F, facing, -1, light);
			return;
		}
		// 烘焙失败 / 没有世界绘制上下文：回退到逐元素实时绘制（不删回退，否则 JS 牌会全黑）
		JSSignEngine.JSSignContext context = new JSSignEngine.JSSignContext(lineIds, 0, selectedIds, routeNumbers, backgroundColor, cellSize, signKey, pos, routeNumberMap, width);
		JSDrawContext drawContext = new JSDrawContext(matrices, vertexConsumers, facing, startX, startY, cellSize, lineIds.length, transparentBlack, backgroundColor, width);
		JSSignEngine.render(scriptId, signKey, drawContext, new JSSignEngine.JSSignAPI(context, scriptId));
	}

	/**
	 * JS 整牌贴图的内容指纹（来源 RenderCRTRailwaySign#buildJSContentKey）：
	 * 牌面总宽 + 格高 + 底色 + 透明黑 + 每格 signId + 选中线路/车站/出口 id + 线路编号。
	 * 任一变化 → JSSignTextureBaker 立即重烘；不变则复用上一张（脚本动画由烘焙器 1s 节流刷新）。
	 * 样式脚本 id 与牌面位置已包含在 {@code signKey} 里，不再重复计入。
	 */
	private static long buildJSContentKey(String[] lineIds, LongAVLTreeSet selectedIds, String[] routeNumbers, int backgroundColor, float cellSize, boolean transparentBlack, float width) {
		long hash = 1125899906842597L;
		hash = hash * 31L + Float.floatToIntBits(width);
		hash = hash * 31L + Float.floatToIntBits(cellSize);
		hash = hash * 31L + backgroundColor;
		hash = hash * 31L + (transparentBlack ? 1 : 0);
		if (lineIds != null) {
			for (final String signId : lineIds) {
				hash = hash * 31L + (signId == null ? 0 : signId.hashCode());
			}
		}
		if (selectedIds != null) {
			for (final it.unimi.dsi.fastutil.longs.LongIterator iterator = selectedIds.iterator(); iterator.hasNext(); ) {
				final long id = iterator.nextLong();
				hash = hash * 31L + (int) (id ^ (id >>> 32));
			}
		}
		if (routeNumbers != null) {
			for (final String routeNumber : routeNumbers) {
				hash = hash * 31L + (routeNumber == null ? 0 : routeNumber.hashCode());
			}
		}
		return hash;
	}

	private static void refreshJSCache() {
		long now = System.currentTimeMillis();
		if (now - lastJSRefreshTime >= 500L) {
			lastJSRefreshTime = now;
			JSSignEngine.clearLegacyResultCache();
		}

	}

	private static void renderJSSign(String signId, MatrixStack matrices, VertexConsumerProvider vertexConsumers, BlockPos pos, String[] signIds, LongAVLTreeSet selectedIds, String[] routeNumbers, Direction facing, int backgroundColor, float x, float size, boolean flipCustomText, boolean transparentBlack, float y) {
		refreshJSCache();
		String scriptId = signId.startsWith("crt_js_") ? signId.substring("crt_js_".length()).replace("_flipped", "") : "";
		if (!scriptId.isEmpty()) {
			JSSignEngine.JSSignContext context = new JSSignEngine.JSSignContext(signIds, 0, selectedIds, routeNumbers, backgroundColor, size);
			Object result = JSSignEngine.execute(scriptId, context);
			JSSignEngine.JSSignResult cellResult = result instanceof JSSignEngine.JSSignResult ? (JSSignEngine.JSSignResult) result : JSSignEngine.toCellResults(result, 1)[0];
			renderJSSignCell(cellResult, matrices, vertexConsumers, facing, size, x, flipCustomText, transparentBlack, backgroundColor, y);
		}
	}

	private static void renderJSSignCell(JSSignEngine.JSSignResult result, MatrixStack matrices, VertexConsumerProvider vertexConsumers, Direction facing, float size, float x, boolean flipCustomText, boolean transparentBlack, int backgroundColor, float y) {
		if (result.isError()) {
			renderCustomTextCRT(result.getText(), matrices, vertexConsumers, facing, size, x, flipCustomText, size, backgroundColor, FontType.SOURCE_HAN_REGULAR, false, true, false, (SignTextStyleConfig.SignTextStyle) null, true, 1.0F, new Color(16711680));
		} else {
			int textColor = result.getTextColor() != 0 ? result.getTextColor() : (transparentBlack ? 0 : (isLightBackground(backgroundColor == 0 ? -1 : backgroundColor | -16777216) ? 0 : -1));
			Color finalTextColor = transparentBlack ? TEXT_COLOR : new Color(textColor, true);
			if (transparentBlack) {
				renderCustomTextCRT(result.getText(), matrices, vertexConsumers, facing, size, x, false, size, 0, FONT_TYPE, false, true, false, (SignTextStyleConfig.SignTextStyle) null, false, result.getTextSize(), TEXT_COLOR, y, 0.0F);
			} else {
				SignTextStyleConfig.SignTextStyle style = new SignTextStyleConfig.SignTextStyle(textColor, result.getTextSize(), result.isTextBold());
				int bg = result.getBackgroundColor() != 0 ? result.getBackgroundColor() : backgroundColor;
				renderCustomTextCRT(result.getText(), matrices, vertexConsumers, facing, size, x, flipCustomText, size, bg, FONT_TYPE, false, true, false, style, true, 1.0F, finalTextColor);
			}
		}
	}

	public static boolean isJSSign(String signId) {
		return signId != null && signId.startsWith("crt_js_");
	}

	public static void renderJSTextInBox(String text, MatrixStack matrices, VertexConsumerProvider vertexConsumers, Direction facing, float boxX, float boxY, float boxW, float boxH, int color, float scale, boolean bold, boolean centered) {
		if (text != null && !text.isEmpty() && !(boxW <= 0.0F) && !(boxH <= 0.0F)) {
			SignTextStyleConfig.SignTextStyle style = new SignTextStyleConfig.SignTextStyle(color, scale, bold);
			final JSDrawSink sink = JSDrawSink.current();
			if (sink != null) {
				// 画布模式（整牌 JS 预烘焙）：文字同样画进 JSDrawSink，否则烘焙贴图里会缺文字。
				drawCanvasText(sink, text, boxH, boxX, false, boxW, 0, FONT_TYPE, false, centered, style, 1.0F, boxY, boxW);
				return;
			}
			renderCustomTextCRT(text, matrices, vertexConsumers, facing, boxH, boxX, false, boxW, 0, FONT_TYPE, false, centered, false, style, false, 1.0F, new Color(color, true), boxY, boxW);
		}
	}

	public static void renderJSTexture(Identifier textureId, MatrixStack matrices, VertexConsumerProvider vertexConsumers, Direction facing, float x, float y, float w, float h, int color) {
		if (!(w <= 0.0F) && !(h <= 0.0F)) {
			final JSDrawSink sink = JSDrawSink.current();
			if (sink != null) {
				sink.drawTexture(textureId, x, y, w, h, color);
				return;
			}
			drawTexturedRect(matrices, vertexConsumers, textureId, x, y, w, h, 0.0F, 0.0F, 1.0F, 1.0F, facing, color);
		}
	}

	public static void renderJSRect(MatrixStack matrices, VertexConsumerProvider vertexConsumers, Direction facing, float x, float y, float w, float h, int color) {
		if (!(w <= 0.0F) && !(h <= 0.0F)) {
			final JSDrawSink sink = JSDrawSink.current();
			if (sink != null) {
				sink.drawTexture(WHITE_TEXTURE, x, y, w, h, color);
				return;
			}
			drawTexturedRect(matrices, vertexConsumers, WHITE_TEXTURE, x, y, w, h, facing, color);
		}
	}

	public static void renderJSLine(MatrixStack matrices, VertexConsumerProvider vertexConsumers, Direction facing, float x1, float y1, float x2, float y2, float thickness, int color) {
		float dx = x2 - x1;
		float dy = y2 - y1;
		float length = (float) Math.sqrt((double) (dx * dx + dy * dy));
		if (!(length <= 1.0E-4F) && !(thickness <= 0.0F)) {
			float angle = (float) Math.atan2((double) dy, (double) dx);
			float midX = (x1 + x2) / 2.0F;
			float midY = (y1 + y2) / 2.0F;
			final JSDrawSink sink = JSDrawSink.current();
			if (sink != null) {
				sink.drawRotatedQuad(midX, midY, length, thickness, angle, color);
				return;
			}
			matrices.push();
			final RenderLayer renderLayer = RenderLayer.getEntityTranslucent(WHITE_TEXTURE);
			final VertexConsumer vertexConsumer = vertexConsumers.getBuffer(renderLayer);
			matrices.translate(midX, midY, 0.0F);
			matrices.multiply(new Quaternionf().rotationZ(angle));
			IDrawing.drawTexture(matrices, vertexConsumer, -length / 2.0F, -thickness / 2.0F, length, thickness, 0.0F, 0.0F, 1.0F, 1.0F, facing, color, 15728880);
			matrices.pop();
		}
	}

	// ---------------------------------------------------------------- 兼容 API（供 CRTRailwaySignEditor/legacy 与界面预览使用）
	// 来源：MTR 4.0 RenderCRTRailwaySign L254/L258/L521/L573。
	// 目标侧世界渲染仍走上面的 MatrixStack 实现；这里额外提供 GraphicsHolder / StoredMatrixTransformations
	// 形态的入口，画布模式（JSDrawSink 活跃）时直接把几何画进预览贴图。

	/** 最近一次进入这些兼容 API 时使用的世界渲染上下文（仅世界渲染线程使用）。 */
	private static MatrixStack compatMatrices;
	private static VertexConsumerProvider compatVertexConsumers;

	/** 供墙挂指示牌等外部调用方在绘制前建立兼容上下文（随后调用公开的数据驱动绘制 API）。 */
	public static void setCompatContext(@Nullable MatrixStack matrices, @Nullable VertexConsumerProvider vertexConsumers) {
		compatMatrices = matrices;
		compatVertexConsumers = vertexConsumers;
	}

	public static void drawSignCRT(GraphicsHolder graphicsHolder, @Nullable StoredMatrixTransformations storedMatrixTransformations, BlockPos pos, String signId, float x, float y, float size, float maxWidthLeft, float maxWidthRight, LongAVLTreeSet selectedIds, String[] routeNumbers, Direction facing, int backgroundColor, RenderRailwaySign.DrawTexture drawTexture, boolean transparentBlack, String[] signIds, int globalBgColor) {
		drawSignCRT(graphicsHolder, storedMatrixTransformations, pos, signId, x, y, size, size, maxWidthLeft, maxWidthRight, selectedIds, routeNumbers, facing, backgroundColor, drawTexture, transparentBlack, signIds, globalBgColor);
	}

	public static void drawSignCRT(GraphicsHolder graphicsHolder, @Nullable StoredMatrixTransformations storedMatrixTransformations, BlockPos pos, String signId, float x, float y, float size, float cellWidth, float maxWidthLeft, float maxWidthRight, LongAVLTreeSet selectedIds, String[] routeNumbers, Direction facing, int backgroundColor, RenderRailwaySign.DrawTexture drawTexture, boolean transparentBlack, String[] signIds, int globalBgColor) {
		final JSDrawSink sink = JSDrawSink.current();
		if (graphicsHolder == null) {
			// 画布模式（界面预览）：MTR 的 drawSign 会走渲染队列收不进画布，这里用 JSDrawSink 直绘。
			if (sink != null) {
				drawSignIntoCanvas(sink, signId, x, y, size, cellWidth, maxWidthLeft, maxWidthRight, selectedIds, routeNumbers, facing, backgroundColor, transparentBlack, signIds, globalBgColor);
			}
			return;
		}
		// 世界模式：忽略 storedMatrixTransformations（MTR 3.6.3 没有 MTR 4 的 SMT.transform(GraphicsHolder, offset)），
		// 直接用 GraphicsHolder 里的 matrices/vertexConsumers 同步绘制。
		compatMatrices = graphicsHolder.getMatrices();
		compatVertexConsumers = graphicsHolder.getVertexConsumers();
		final float centeredX = x + (cellWidth - size) / 2.0F;
		drawSignCRT(compatMatrices, compatVertexConsumers, pos, signId, centeredX, y, size, maxWidthLeft, maxWidthRight, selectedIds, routeNumbers, facing, backgroundColor, drawTexture, transparentBlack, signIds, globalBgColor);
	}

	/** 画布模式的单格绘制：底色 + 图标贴图 / 自定义文字。 */
	private static void drawSignIntoCanvas(JSDrawSink sink, String signId, float x, float y, float size, float cellWidth, float maxWidthLeft, float maxWidthRight, LongAVLTreeSet selectedIds, String[] routeNumbers, Direction facing, int backgroundColor, boolean transparentBlack, String[] signIds, int globalBgColor) {
		final CustomResources.CustomSign sign = RenderRailwaySign.getSign(signId);
		if (sign == null) {
			return;
		}
		final float centeredX = x + (cellWidth - size) / 2.0F;
		final boolean isStation = signId.equals("station") || signId.equals("station_flipped");
		final boolean isStationNameCRT = signId.startsWith("crt_station_name");
		final boolean isRouteNumber = signId.equals("crt_route_number") || signId.equals("crt_route_number_flipped");
		if (!sign.hasCustomText()) {
			sink.drawTexture(WHITE_TEXTURE, x, y, cellWidth, size, transparentBlack ? 0 : backgroundColor | 0xFF000000);
			final float signSize = (sign.small ? 0.75F : 1.0F) * size;
			final float margin = (size - signSize) / 2.0F;
			if (sign.flipTexture) {
				sink.drawTextureFlipped(sign.textureId, centeredX + margin, y + margin, signSize, signSize, -1);
			} else {
				sink.drawTexture(sign.textureId, centeredX + margin, y + margin, signSize, signSize, -1);
			}
		} else {
			final String signText = resolveSignText(signId, sign, selectedIds, routeNumbers, isStation || isStationNameCRT, isRouteNumber);
			SignTextStyleConfig.SignTextStyle style = SignTextStyleConfig.get(signId);
			if (style == null && signId.endsWith("_flipped")) {
				style = SignTextStyleConfig.get(signId.substring(0, signId.length() - "_flipped".length()));
			}
			drawCanvasText(sink, signText, size, x, false, cellWidth, globalBgColor, isRouteNumber ? getNumberFontType(signText) : FONT_TYPE, isRouteNumber, isRouteNumber || isStationNameCRT, style, 1.0F, y, cellWidth);
		}
	}

	/**
	 * 数据驱动版的线路牌区域渲染（来源 L573）。
	 *
	 * <p>{@code storedMatrixTransformations} 仅用于兼容签名：世界模式用最近一次
	 * {@link #drawSignCRT(GraphicsHolder, StoredMatrixTransformations, BlockPos, String, float, float, float, float, float, float, LongAVLTreeSet, String[], Direction, int, RenderRailwaySign.DrawTexture, boolean, String[], int)}
	 * 建立的 GraphicsHolder 上下文；画布模式走 {@link JSDrawSink}。</p>
	 */
	public static void renderRouteNumberV2Regions(@Nullable StoredMatrixTransformations storedMatrixTransformations, String[] signIds, LongAVLTreeSet selectedIds, LongFunction<String> routeNumberGetter, IntFunction<long[]> cellColorGetter, Direction facing, float size, float cellStep, Map<Long, String> routeNameByColor, int[] cellBackgroundColors) {
		if (signIds == null) {
			return;
		}
		for (int i = 0; i < signIds.length; ++i) {
			if (signIds[i] != null && isRouteNumberV2(signIds[i])) {
				int start;
				for (start = i; start > 0 && signIds[start - 1] != null && signIds[start - 1].equals(signIds[i]); --start) {
				}
				int v2End;
				for (v2End = i; v2End < signIds.length - 1 && signIds[v2End + 1] != null && signIds[v2End + 1].equals(signIds[i]); ++v2End) {
				}

				final boolean regionFlipped = ROUTE_NUMBER_V2_FLIPPED.equals(signIds[start]);
				long[] colors = null;
				for (int c = start; c <= v2End && colors == null; ++c) {
					final long[] cellColors = cellColorGetter == null ? null : cellColorGetter.apply(c);
					if (cellColors != null && cellColors.length > 0) {
						colors = cellColors;
					}
				}
				if (colors == null) {
					final java.util.List<Long> selected = new ArrayList<>();
					if (selectedIds != null) {
						for (final it.unimi.dsi.fastutil.longs.LongIterator iterator = selectedIds.iterator(); iterator.hasNext(); ) {
							final long color = iterator.nextLong();
							if (color > 0L && routeNameByColor != null && routeNameByColor.containsKey(color)) {
								selected.add(color);
							}
						}
					}
					colors = new long[selected.size()];
					for (int c = 0; c < colors.length; c++) {
						colors[c] = selected.get(c);
					}
				}

				if (colors.length == 0) {
					i = v2End;
				} else {
					final int extraBlanks = Math.max(0, colors.length - (v2End - start + 1));
					int regionStart = start;
					int end = v2End;
					for (int c = v2End + 1; c < signIds.length && c <= v2End + extraBlanks; end = c++) {
						final String nextSignId = signIds[c];
						if (nextSignId != null && !nextSignId.isEmpty()) {
							break;
						}
					}
					if (regionFlipped) {
						final int rightAbsorbed = end - v2End;
						for (int c = start - 1; c >= 0 && c >= start - (extraBlanks - rightAbsorbed); regionStart = c--) {
							final String nextSignId = signIds[c];
							if (nextSignId != null && !nextSignId.isEmpty()) {
								break;
							}
						}
					}
					for (int cell = regionStart; cell <= end; ++cell) {
						final int cellBg = cellBackgroundColors != null && cellBackgroundColors[cell] != 0 ? cellBackgroundColors[cell] : 16777215;
						renderRouteNumberV2CellGeneric(signIds, cell, regionStart, end, colors, routeNameByColor, routeNumberGetter, facing, size, cellStep, cellBg, regionFlipped);
					}
					i = end;
				}
			}
		}
	}

	private static void renderRouteNumberV2CellGeneric(String[] signIds, int cellIndex, int regionStart, int regionEnd, long[] colors, Map<Long, String> routeNameByColor, LongFunction<String> routeNumberGetter, Direction facing, float size, float cellStep, int backgroundColor, boolean regionFlipped) {
		final String cellSignId = signIds[cellIndex];
		final boolean flipped = ROUTE_NUMBER_V2_FLIPPED.equals(cellSignId) || (cellSignId == null || cellSignId.isEmpty()) && regionFlipped;
		final int shownRoutes = Math.min(regionEnd - regionStart + 1, colors.length);
		final int routeIndex = flipped ? regionEnd - cellIndex : cellIndex - regionStart;
		if (routeIndex < shownRoutes) {
			final long routeColorLong = colors[routeIndex];
			final int routeColor = (int) routeColorLong | -16777216;
			final String routeName = routeNameByColor == null ? null : routeNameByColor.get(routeColorLong);
			String number = routeNumberGetter == null ? "" : routeNumberGetter.apply(routeColorLong);
			if (number == null) {
				number = "";
			}
			if (number.isEmpty()) {
				number = deriveNumberFromName(routeName);
			}
			final String text = stripNumberFromName(routeName, number);
			final boolean isTextCell = flipped ? cellIndex == regionEnd - shownRoutes + 1 : cellIndex == regionStart + shownRoutes - 1;
			final float cellX = (float) cellIndex * cellStep;
			if (flipped) {
				drawSolidRectGeneric(facing, cellX + 0.7F * cellStep, 0.2F * size, 0.3F * cellStep, 0.8F * size, routeColor);
				if (!number.isEmpty()) {
					drawNumberBlockGeneric(facing, cellX, 0.0F, 0.7F * cellStep, size, number);
				}
				if (isTextCell && !text.isEmpty()) {
					final float textStart = cellX + (number.isEmpty() ? 0.7F : 0.0F) * cellStep;
					SignTextStyleConfig.SignTextStyle style = SignTextStyleConfig.get(signIds[cellIndex]);
					if (style == null) {
						style = SignTextStyleConfig.get(ROUTE_NUMBER_V2);
					}
					drawTextGeneric(text, facing, size, textStart, true, 100.0F, backgroundColor, FontType.SOURCE_HAN_REGULAR, false, false, style, 0.8F, 0.0F, 0.0F);
				}
			} else {
				drawSolidRectGeneric(facing, cellX, 0.2F * size, 0.3F * cellStep, 0.8F * size, routeColor);
				if (!number.isEmpty()) {
					drawNumberBlockGeneric(facing, cellX + 0.3F * cellStep, 0.0F, 0.7F * cellStep, size, number);
				}
				if (isTextCell && !text.isEmpty()) {
					final float textStart = cellX + (number.isEmpty() ? 0.4F : 1.0F) * cellStep;
					final SignTextStyleConfig.SignTextStyle style = SignTextStyleConfig.get(signIds[cellIndex]);
					drawTextGeneric(text, facing, size, textStart, false, 100.0F, backgroundColor, FontType.SOURCE_HAN_REGULAR, false, false, style, 0.8F, 0.0F, 0.0F);
				}
			}
		}
	}

	private static void drawSolidRectGeneric(Direction facing, float x, float y, float width, float height, int color) {
		final JSDrawSink sink = JSDrawSink.current();
		if (sink != null) {
			sink.drawTexture(WHITE_TEXTURE, x, y, width, height, color);
			return;
		}
		if (compatMatrices != null && compatVertexConsumers != null) {
			drawTexturedRect(compatMatrices, compatVertexConsumers, WHITE_TEXTURE, x, y, width, height, facing, color);
		}
	}

	private static void drawNumberBlockGeneric(Direction facing, float x, float y, float w, float h, String number) {
		drawSolidRectGeneric(facing, x, y, w, h, -1);
		drawNumberInBoxGeneric(facing, x, y, w, h, number);
	}

	private static void drawNumberInBoxGeneric(Direction facing, float boxX, float boxY, float boxW, float boxH, String number) {
		if (number.isEmpty()) {
			return;
		}
		final CustomFontTextureCache.FittedTextTexture fitted = CustomFontTextureCache.instance.getFittedTextTexture(number, getNumberFontType(number), 88, new Color(0, 0, 0));
		if (fitted.width <= 0 || fitted.height <= 0) {
			return;
		}
		final int padding = Math.max(1, Math.round(1.76F));
		final float glyphW = Math.max(1, fitted.width - padding * 2);
		final float glyphH = Math.max(1, fitted.height - padding * 2);
		final float boost = FontRenderUtils.isNumeric(number) ? 1.35F : 1.0F;
		final float scale = Math.min(boxH / glyphH, boxW / glyphW) * boost;
		final float textW = (float) fitted.width * scale;
		final float textH = (float) fitted.height * scale;
		final float textX = boxX + (boxW - textW) / 2.0F;
		final float textY = boxY + (boxH - textH) / 2.0F;
		final JSDrawSink sink = JSDrawSink.current();
		if (sink != null) {
			if (fitted.image != null) {
				sink.drawImage(fitted.image, textX, textY, textW, textH, -1);
			} else {
				sink.drawTexture(fitted.identifier, textX, textY, textW, textH, -1);
			}
			return;
		}
		if (compatMatrices != null && compatVertexConsumers != null) {
			drawTexturedRect(compatMatrices, compatVertexConsumers, fitted.identifier, textX, textY, textW, textH, facing, -1);
		}
	}

	private static void drawTextGeneric(String text, Direction facing, float size, float start, boolean flip, float maxWidth, int backgroundColor, FontType fontType, boolean forceFullSizeLines, boolean centerInCell, @Nullable SignTextStyleConfig.SignTextStyle style, float cjkScale, float yOffset, float centerWidth) {
		final JSDrawSink sink = JSDrawSink.current();
		if (sink != null) {
			// 画布模式：文字同样烘焙成贴图后贴进画布。
			drawCanvasText(sink, text, size, start, flip, maxWidth, backgroundColor, fontType, forceFullSizeLines, centerInCell, style, cjkScale, yOffset, centerWidth);
			return;
		}
		if (compatMatrices != null && compatVertexConsumers != null) {
			renderCustomTextCRT(text, compatMatrices, compatVertexConsumers, facing, size, start, flip, maxWidth, backgroundColor, fontType, forceFullSizeLines, centerInCell, false, style, false, cjkScale, (Color) null, yOffset, centerWidth);
		}
	}

	/** 画布模式的文字绘制：与 renderCustomTextCRT 同一套拟合/缩放算法，只是把贴图画进 JSDrawSink。 */
	private static void drawCanvasText(JSDrawSink sink, String signText, float size, float start, boolean flip, float maxWidth, int backgroundColor, FontType fontType, boolean forceFullSizeLines, boolean centerInCell, @Nullable SignTextStyleConfig.SignTextStyle style, float cjkScale, float yOffset, float centerWidth) {
		if (maxWidth <= 0.0F || signText == null) {
			return;
		}
		final int textBackgroundColor = backgroundColor | 0xFF000000;
		final Color textColor = style != null && style.hasColor() ? new Color(style.textColor) : (isLightBackground(textBackgroundColor) ? TEXT_COLOR : new Color(255, 255, 255));
		final float sizeMult = style != null ? style.textSize : 1.0F;
		final boolean bold = style != null && style.textBold;
		final FontType renderFontType = bold ? FontType.SOURCE_HAN_BOLD : fontType;
		final List<CustomFontTextureCache.FittedTextTexture> fittedLines = new ArrayList<>();
		final List<Integer> linePaddings = new ArrayList<>();
		final List<Integer> lineRaises = new ArrayList<>();
		int totalGlyphHeight = 0;
		int maxPxWidth = 0;
		int maxPadding = 0;
		for (final String line : signText.split("\\|")) {
			if (!line.isEmpty()) {
				final boolean cjk = containsCJK(line);
				final int lineFontSize = !cjk && !forceFullSizeLines ? Math.round(44.0F) : Math.round(88.0F * cjkScale);
				final CustomFontTextureCache.FittedTextTexture fitted = CustomFontTextureCache.instance.getFittedTextTexture(line, renderFontType, lineFontSize, textColor, bold);
				if (fitted.width <= 0 || fitted.height <= 0) {
					return;
				}
				final int padding = Math.max(2, Math.round(lineFontSize * 0.08F));
				fittedLines.add(fitted);
				linePaddings.add(padding);
				lineRaises.add(!cjk && !forceFullSizeLines ? Math.round(lineFontSize * 0.7F) : 0);
				totalGlyphHeight += Math.max(1, fitted.height - padding * 2);
				maxPxWidth = Math.max(maxPxWidth, fitted.width);
				maxPadding = Math.max(maxPadding, padding);
			}
		}
		if (fittedLines.isEmpty()) {
			return;
		}
		final int lineGapPx = 0;
		totalGlyphHeight += lineGapPx * (fittedLines.size() - 1);
		final float pixelToWorld = size / totalGlyphHeight;
		final float blockWidth = maxPxWidth * pixelToWorld;
		final float blockHeight = totalGlyphHeight * pixelToWorld;
		final float fitScale = Math.min(1.0F, maxWidth / blockWidth);
		final float scaleY = centerInCell ? sizeMult : fitScale * sizeMult;
		final float scaleX = centerInCell ? Math.min(sizeMult, maxWidth / blockWidth) : fitScale * sizeMult;
		final float width = blockWidth * scaleX;
		final float height = blockHeight * scaleY;
		final float x1;
		if (centerInCell) {
			final float glyphWidth = Math.max(1, maxPxWidth - maxPadding * 2) * pixelToWorld * scaleX;
			x1 = start + (centerWidth > 0.0F ? (centerWidth - glyphWidth) / 2.0F : (size - glyphWidth) / 2.0F);
		} else {
			x1 = flip ? start - width : start;
		}
		final float firstRaise = lineRaises.isEmpty() ? 0.0F : lineRaises.get(0) * pixelToWorld * scaleY;
		float lineY = yOffset + (size - height) / 2.0F + firstRaise / 2.0F;
		for (int i = 0; i < fittedLines.size(); ++i) {
			final CustomFontTextureCache.FittedTextTexture lineTexture = fittedLines.get(i);
			final int padding = linePaddings.get(i);
			final int raise = lineRaises.get(i);
			final float lineW = (float) lineTexture.width * pixelToWorld * scaleX;
			final float lineH = (float) lineTexture.height * pixelToWorld * scaleY;
			final float lineX;
			if (centerInCell) {
				final float lineGlyphWidth = Math.max(1, lineTexture.width - padding * 2) * pixelToWorld * scaleX;
				final float lineCenterX = start + (centerWidth > 0.0F ? (centerWidth - lineGlyphWidth) / 2.0F : (size - lineGlyphWidth) / 2.0F);
				lineX = lineCenterX - padding * pixelToWorld * scaleX;
			} else {
				lineX = flip ? start - lineW + padding * pixelToWorld * scaleX : x1 - padding * pixelToWorld * scaleX;
			}
			final float finalLineY = lineY - (padding + raise) * pixelToWorld * scaleY;
			final float glyphLineHeight = Math.max(1, lineTexture.height - padding * 2) * pixelToWorld * scaleY;
			if (lineTexture.image != null) {
				sink.drawImage(lineTexture.image, lineX, finalLineY, lineW, lineH, -1);
			} else {
				sink.drawTexture(lineTexture.identifier, lineX, finalLineY, lineW, lineH, -1);
			}
			lineY += glyphLineHeight + lineGapPx * pixelToWorld * scaleY;
		}
	}

	static {
		FONT_TYPE = FontType.SOURCE_HAN_REGULAR;
		TEXT_COLOR = new Color(0, 0, 0);
		WHITE_TEXTURE = new Identifier("mtr", "textures/block/white.png");
		lastJSRefreshTime = 0L;
	}
}