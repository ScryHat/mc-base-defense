package com.scryhat.basedefense.neoforge;

import com.mojang.serialization.Codec;
import com.scryhat.basedefense.BaseDefense;
import com.scryhat.basedefense.platform.EntityAttachment;
import com.scryhat.basedefense.platform.Platform;
import java.util.Set;
import java.util.function.BiFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.jspecify.annotations.Nullable;

/** {@link Platform} on NeoForge: FML and NeoForge's data attachments. */
final class NeoForgePlatform implements Platform {
	private final DeferredRegister<AttachmentType<?>> attachmentTypes =
			DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, BaseDefense.MOD_ID);

	NeoForgePlatform(IEventBus modBus) {
		attachmentTypes.register(modBus);
	}

	@Override
	public boolean isDevelopmentEnvironment() {
		return !FMLEnvironment.isProduction();
	}

	@Override
	public <T> EntityAttachment<T> persistentAttachment(String name, Codec<T> codec) {
		// Never asked for: get() checks hasData first, so an entity without the value reads as null.
		AttachmentType<T> type = AttachmentType.<T>builder(() -> {
			throw new IllegalStateException("No default for attachment " + BaseDefense.id(name));
		}).serialize(codec.fieldOf("value")).build();
		attachmentTypes.register(name, () -> type);
		return new EntityAttachment<>() {
			@Override
			public @Nullable T get(Entity entity) {
				return entity.getExistingDataOrNull(type);
			}

			@Override
			public void set(Entity entity, T value) {
				entity.setData(type, value);
			}

			@Override
			public boolean has(Entity entity) {
				return entity.hasData(type);
			}
		};
	}

	@Override
	public <T extends BlockEntity> BlockEntityType<T> blockEntityType(BiFunction<BlockPos, BlockState, T> factory, Block block) {
		return new BlockEntityType<>(factory::apply, Set.of(block));
	}
}
