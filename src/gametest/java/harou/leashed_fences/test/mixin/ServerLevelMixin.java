package harou.leashed_fences.test.mixin;

import harou.leashed_fences.test.SoundRecorder;

import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;

import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Test only: lets the tests see which sounds the server plays. Every sound goes through one of these two methods.
 */
@Mixin(ServerLevel.class)
public class ServerLevelMixin {
	@Inject(
		method = "playSeededSound(Lnet/minecraft/world/entity/Entity;DDDLnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
		at = @At("HEAD")
	)
	private void recordSoundAtPosition(@Nullable Entity except, double x, double y, double z, Holder<SoundEvent> sound,
			SoundSource source, float volume, float pitch, long seed, CallbackInfo ci) {
		SoundRecorder.record(sound);
	}

	@Inject(
		method = "playSeededSound(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/core/Holder;Lnet/minecraft/sounds/SoundSource;FFJ)V",
		at = @At("HEAD")
	)
	private void recordSoundAtEntity(@Nullable Entity except, Entity sourceEntity, Holder<SoundEvent> sound,
			SoundSource source, float volume, float pitch, long seed, CallbackInfo ci) {
		SoundRecorder.record(sound);
	}
}
