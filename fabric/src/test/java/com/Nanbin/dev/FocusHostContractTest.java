package com.Nanbin.dev;

import com.Nanbin.client.CRTRailwaySignEditor.editor.CRTEditorWidgets;
import com.Nanbin.client.Screen.CRTSignEditorScreen;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/**
 * CRT 编辑器「焦点宿主」契约自检。
 *
 * <p>背景：issue #6 里在编辑器里点一下文本框就崩游戏，根因是
 * {@link CRTEditorWidgets.FocusHost#clearFocus()} 原本是抽象方法，而发包产物里的
 * {@code CRTSignEditorScreen} class 没有带上这个实现（控件库与界面不是同一批产物），
 * 运行时解析接口方法抛 {@link AbstractMethodError}，直接 FATAL 崩服。</p>
 *
 * <p>这里校验三件事：</p>
 * <ol>
 *   <li>{@code clearFocus()} 必须是默认方法 —— 这样没实现它的宿主类只会退化成空操作，不会崩；</li>
 *   <li>{@code CRTSignEditorScreen} 必须提供 public 的 {@code clearFocus()} —— 正常路径下焦点会被正确清掉；</li>
 *   <li>接口里其余抽象方法也必须被界面类实现出来 —— 防止以后接口再加方法时又出现「class 与接口不同步」，
 *       那类问题只有运行到那一步才会炸，在这里先挡住。</li>
 * </ol>
 *
 * <p>运行方式：{@code ./gradlew :fabric:1.20.1:focusHostTest}</p>
 */
public final class FocusHostContractTest {

	private FocusHostContractTest() {
	}

	public static void main(String[] args) throws Exception {
		final Method clearFocus = CRTEditorWidgets.FocusHost.class.getMethod("clearFocus");
		check("FocusHost.clearFocus() 不能是抽象方法（旧版宿主 class 会抛 AbstractMethodError）", !Modifier.isAbstract(clearFocus.getModifiers()));
		check("FocusHost.clearFocus() 必须是 public", Modifier.isPublic(clearFocus.getModifiers()));

		final Method screenClearFocus = CRTSignEditorScreen.class.getMethod("clearFocus");
		check("CRTSignEditorScreen 必须提供 public 的 clearFocus()", Modifier.isPublic(screenClearFocus.getModifiers()) && !Modifier.isAbstract(screenClearFocus.getModifiers()));

		// 接口里每个抽象方法，界面类都必须有 public 的具体实现，否则运行到那一步会抛 AbstractMethodError
		for (final Method method : CRTEditorWidgets.FocusHost.class.getMethods()) {
			if (!Modifier.isAbstract(method.getModifiers())) {
				continue;
			}
			final Method implementation = CRTSignEditorScreen.class.getMethod(method.getName(), method.getParameterTypes());
			check("CRTSignEditorScreen 必须实现 FocusHost." + method.getName() + "()",
					Modifier.isPublic(implementation.getModifiers()) && !Modifier.isAbstract(implementation.getModifiers()));
		}

		// 模拟「宿主 class 是旧版、没带 clearFocus 实现」：只实现其余方法的宿主调用 clearFocus 不应抛 AbstractMethodError
		final CRTEditorWidgets.FocusHost legacyHost = new CRTEditorWidgets.FocusHost() {
			@Override
			public void requestFocus(CRTEditorWidgets.Widget widget) {
			}

			@Override
			public CRTEditorWidgets.Widget getFocusedWidget() {
				return null;
			}

			@Override
			public void widgetLayoutChanged() {
			}

			@Override
			public void openDropdown(CRTEditorWidgets.Dropdown dropdown) {
			}

			@Override
			public CRTEditorWidgets.Dropdown getOpenDropdown() {
				return null;
			}

			@Override
			public void closeDropdown() {
			}
		};
		try {
			legacyHost.clearFocus();
		} catch (AbstractMethodError e) {
			throw new AssertionError("FocusHost.clearFocus() 退化成抽象方法：旧版宿主 class 调用会抛 AbstractMethodError（issue #6）", e);
		}

		System.out.println("FocusHost contract OK");
	}

	private static void check(String message, boolean condition) {
		if (!condition) {
			throw new AssertionError(message);
		}
	}
}