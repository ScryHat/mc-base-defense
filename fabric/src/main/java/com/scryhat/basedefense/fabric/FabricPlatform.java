package com.scryhat.basedefense.fabric;

import com.mojang.serialization.Codec;
import com.scryhat.basedefense.BaseDefense;
import com.scryhat.basedefense.platform.EntityAttachment;
import com.scryhat.basedefense.platform.Platform;
import java.util.function.BiFunction;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import org.jspecify.annotations.Nullable;

/** {@link Platform} on Fabric: Fabric Loader and Fabric API's data attachments. */
final class FabricPlatform implements Platform {
	@Override
	public boolean isDevelopmentEnvironment() {
		return FabricLoader.getInstance().isDevelopmentEnvironment();
	}

	@Override
	public <T> EntityAttachment<T> persistentAttachment(String name, Codec<T> codec) {
		AttachmentType<T> type = AttachmentRegistry.createPersistent(BaseDefense.id(name), codec);
		return new EntityAttachment<>() {
			@Override
			public @Nullable T get(Entity entity) {
				return entity.getAttached(type);
			}

			@Override
			public void set(Entity entity, T value) {
				entity.setAttached(type, value);
			}

			@Override
			public boolean has(Entity entity) {
				return entity.hasAttached(type);
			}
		};
	}

	@Override
	public <T extends BlockEntity> BlockEntityType<T> blockEntityType(BiFunction<BlockPos, BlockState, T> factory, Block block) {
		return FabricBlockEntityTypeBuilder.<T>create(factory::apply, block).build();
	}
}
