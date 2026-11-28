package com.Nanbin.Registry;

import com.Nanbin.Init;
import com.Nanbin.Items.Items;
import org.mtr.mapping.registry.ItemRegistryObject;
import org.mtr.mapping.tool.HolderBase;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 物品补注册。
 *
 * <p>部分自定义物品（{@code Items} 里的 11 个）在个别启动时序下只被构造、没有真正注册进
 * {@code Registries.ITEM}，Fabric 在冻结注册表时会抛
 * {@code Some intrusive holders were not registered} 直接崩客户端。这里在注册表冻结前
 * 把漏掉的物品补注册一次（已注册的跳过，正常时序下不会做任何事）。</p>
 *
 * <p>用反射按加载器/版本的映射名查找注册表，避免共享源码里出现版本相关类名。</p>
 */
public final class LateItemRegistration {

	private static final String[] ITEM_IDS = {
			"phone",
			"crt_apg_door_1", "crt_apg_glass_1", "crt_apg_glass_end_1",
			"crt_apg_door_2", "crt_apg_glass_2", "crt_apg_glass_end_2",
			"crt_psd_glass_1", "crt_psd_glass_end_1", "crt_psd_door_1",
			"crt_escalator"
	};

	private LateItemRegistration() {
	}

	public static void apply() {
		final Object registry = findRegistry();
		if (registry == null) {
			Init.LOGGER.warn("LateItemRegistration: item registry not found, skipped");
			return;
		}
		final Object[] items = {
				Items.PHONE, Items.CRT_APG_DOOR_1, Items.CRT_APG_GLASS_1, Items.CRT_APG_GLASS_END_1,
				Items.CRT_APG_DOOR_2, Items.CRT_APG_GLASS_2, Items.CRT_APG_GLASS_END_2,
				Items.CRT_PSD_GLASS_1, Items.CRT_PSD_GLASS_END_1, Items.CRT_PSD_DOOR_1, Items.CRT_ESCALATOR
		};
		final Method getExisting = findGet(registry, identifier("nanbin", "probe"));
		final Method register = findRegister(registry, identifier("nanbin", "probe"));
		if (getExisting == null || register == null) {
			Init.LOGGER.warn("LateItemRegistration: registry api not found (get={}, register={}, id={}), skipped",
					getExisting, register, identifier("nanbin", "probe"));
			return;
		}
		int registered = 0;
		for (int i = 0; i < ITEM_IDS.length && i < items.length; i++) {
			try {
				final Object identifier = identifier("nanbin", ITEM_IDS[i]);
				final Object item = HolderBase.class.getField("data").get(((ItemRegistryObject) items[i]).get());
				if (identifier == null || item == null) {
					continue;
				}
				final Object existing = getExisting.invoke(registry, identifier);
				if (existing != null) {
					continue;
				}
				register.invoke(null, registry, identifier, item);
				registered++;
			} catch (Throwable t) {
				Init.LOGGER.warn("LateItemRegistration: failed to register nanbin:{}: {}", ITEM_IDS[i], t.toString());
			}
		}
		if (registered > 0) {
			Init.LOGGER.warn("LateItemRegistration: registered {} missing custom items", registered);
		}
	}

	private static Object findRegistry() {
		for (final String className : new String[]{
				"net.minecraft.registry.Registries",
				"net.minecraft.util.registry.Registry",
				"net.minecraft.core.registries.BuiltInRegistries",
				"net.minecraft.core.Registry"
		}) {
			try {
				final Field field = Class.forName(className).getField("ITEM");
				final Object registry = field.get(null);
				if (registry != null) {
					return registry;
				}
			} catch (Throwable ignored) {
			}
		}
		return null;
	}

	private static Method findGet(Object registry, Object sampleIdentifier) {
		if (sampleIdentifier == null) {
			return null;
		}
		for (final Method method : registry.getClass().getMethods()) {
			final Class<?>[] types = method.getParameterTypes();
			if (method.getName().equals("get") && types.length == 1 && types[0].isInstance(sampleIdentifier)) {
				return method;
			}
		}
		return null;
	}

	private static Method findRegister(Object registry, Object sampleIdentifier) {
		if (sampleIdentifier == null) {
			return null;
		}
		final java.util.List<Class<?>> candidates = new java.util.ArrayList<>();
		candidates.add(registry.getClass());
		for (final Class<?> className : new Class<?>[]{
				safeClass("net.minecraft.registry.Registry"),
				safeClass("net.minecraft.core.Registry"),
				safeClass("net.minecraft.util.registry.Registry")
		}) {
			if (className != null) {
				candidates.add(className);
			}
		}
		for (final Class<?> candidate : candidates) {
			for (final Method method : candidate.getMethods()) {
				final Class<?>[] types = method.getParameterTypes();
				if (method.getName().equals("register") && types.length == 3
						&& types[0].isInstance(registry)
						&& types[1].isInstance(sampleIdentifier)
						&& types[2] == Object.class) {
					return method;
				}
			}
		}
		return null;
	}

	private static Class<?> safeClass(String name) {
		try {
			return Class.forName(name);
		} catch (Throwable t) {
			return null;
		}
	}

	private static Object identifier(String namespace, String path) {
		try {
			final Class<?> identifierClass = Class.forName("org.mtr.mapping.holder.Identifier");
			final Object holder = identifierClass.getConstructor(String.class, String.class).newInstance(namespace, path);
			return HolderBase.class.getField("data").get(holder);
		} catch (Throwable t) {
			System.out.println("[LateItemRegistration] mtr identifier failed: " + t);
		}
		for (final String className : new String[]{"net.minecraft.util.Identifier", "net.minecraft.resources.ResourceLocation"}) {
			try {
				return Class.forName(className).getConstructor(String.class, String.class).newInstance(namespace, path);
			} catch (Throwable ignored) {
			}
		}
		return null;
	}
}
