package com.scryhat.basedefense.registry;

import com.mojang.serialization.Codec;
import com.scryhat.basedefense.entity.BuilderSupply;
import com.scryhat.basedefense.platform.EntityAttachment;
import com.scryhat.basedefense.platform.Platform;

public final class ModAttachments {
	/** The planks and ladders a builder mob has left; saved with the mob. */
	public static final EntityAttachment<BuilderSupply> BUILDER_SUPPLY =
			Platform.get().persistentAttachment("builder_supply", BuilderSupply.CODEC);

	/** The wave a Ward Core wave mob came in; saved with the mob. Mobs without it aren't wave mobs. */
	public static final EntityAttachment<Integer> WAVE =
			Platform.get().persistentAttachment("wave", Codec.INT);

	private ModAttachments() {
	}

	/** Loads the class, creating the attachment types. Call while the mod is being constructed. */
	public static void init() {
	}
}
