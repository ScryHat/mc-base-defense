package com.scryhat.basedefense.registry;

import com.scryhat.basedefense.BaseDefense;
import com.scryhat.basedefense.entity.BuilderSupply;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;

public final class ModAttachments {
	/** The planks and ladders a builder mob has left; saved with the mob. */
	public static final AttachmentType<BuilderSupply> BUILDER_SUPPLY =
			AttachmentRegistry.createPersistent(BaseDefense.id("builder_supply"), BuilderSupply.CODEC);

	private ModAttachments() {
	}

	/** Loads the class, registering the attachment types. */
	public static void init() {
	}
}
