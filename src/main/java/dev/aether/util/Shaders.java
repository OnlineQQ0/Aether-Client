package dev.aether.util;

import dev.aether.AetherClient;
import net.fabricmc.loader.api.FabricLoader;

import java.lang.reflect.Method;

/**
 * Whether Iris draws the world with a shader pack right now. A pack paints the finished picture over everything that was
 * drawn by a pipeline it doesn't know, so what we draw in place of something of the game's would be missing then.
 */
public final class Shaders {
	private static Object iris;
	private static Method inUse;

	static {
		if (FabricLoader.getInstance().isModLoaded("iris")) {
			try {
				Class<?> api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
				iris = api.getMethod("getInstance").invoke(null);
				inUse = api.getMethod("isShaderPackInUse");
			} catch (ReflectiveOperationException e) {
				AetherClient.LOG.warn("Iris is there, but can't be asked about its shader pack", e);
			}
		}
	}

	private Shaders() {
	}

	public static boolean on() {
		if (inUse == null) return false;
		try {
			return (boolean) inUse.invoke(iris);
		} catch (ReflectiveOperationException e) {
			AetherClient.LOG.warn("Iris can't be asked about its shader pack", e);
			inUse = null;
			return false;
		}
	}
}
