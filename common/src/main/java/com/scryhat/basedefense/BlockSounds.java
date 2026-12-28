package com.scryhat.basedefense;

import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;

/** The sounds of a block that the mod plays, the same in every Minecraft version. See {@link Versioned#sounds}. */
public record BlockSounds(Optional<Holder<SoundEvent>> hit, Optional<Holder<SoundEvent>> place, float volume, float pitch) {
}
