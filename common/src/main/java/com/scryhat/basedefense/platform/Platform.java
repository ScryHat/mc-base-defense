package com.scryhat.basedefense.platform;

import com.mojang.serialization.Codec;
import org.jspecify.annotations.Nullable;

/**
 * What common code needs from the mod loader it runs on. Each loader module installs its implementation
 * with {@link #set} first thing in its entrypoint, before {@link com.scryhat.basedefense.BaseDefense#init}.
 *
 * <p>Everything else loader-specific (registration timing, events) lives in the loader modules, which call
 * into common code at the right moment.
 */
public interface Platform {
	/** {@code true} in a development run ({@code runClient}, {@code runServer}, {@code runGametest}). */
	boolean isDevelopmentEnvironment();

	/**
	 * A value that can be attached to any entity and is saved with it, named {@code basedefense:<name>}.
	 * Call while the mod is being constructed, so the loader can register it.
	 */
	<T> EntityAttachment<T> persistentAttachment(String name, Codec<T> codec);

	static Platform get() {
		Platform platform = Holder.platform;
		if (platform == null) {
			throw new IllegalStateException("Base Defense platform not set up: the loader entrypoint must call Platform.set first");
		}
		return platform;
	}

	static void set(Platform platform) {
		Holder.platform = platform;
	}

	final class Holder {
		private static volatile @Nullable Platform platform;

		private Holder() {
		}
	}
}
