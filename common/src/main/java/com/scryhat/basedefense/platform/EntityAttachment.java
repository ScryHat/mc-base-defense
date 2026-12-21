package com.scryhat.basedefense.platform;

import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;

/** A value attached to an entity and saved with it; see {@link Platform#persistentAttachment}. */
public interface EntityAttachment<T> {
	/** The value on {@code entity}, or {@code null} if it has none. */
	@Nullable
	T get(Entity entity);

	void set(Entity entity, T value);

	boolean has(Entity entity);

	default T getOrElse(Entity entity, T fallback) {
		@Nullable T value = get(entity);
		return value == null ? fallback : value;
	}
}
