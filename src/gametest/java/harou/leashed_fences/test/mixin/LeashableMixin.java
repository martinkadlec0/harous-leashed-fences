package harou.leashed_fences.test.mixin;

import harou.leashed_fences.test.LongLeads;

import net.minecraft.world.entity.Leashable;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Test only: while {@link LongLeads#enabled} is set, a lead has no length limit and never breaks from being too
 * long. This is what mods that make leads unbreakable change, so the tests can check the mod works next to them.
 */
@Mixin(Leashable.class)
interface LeashableMixin {
	@Inject(method = "leashSnapDistance", at = @At("HEAD"), cancellable = true)
	private void noSnapDistance(CallbackInfoReturnable<Double> cir) {
		if (LongLeads.enabled) cir.setReturnValue(Double.POSITIVE_INFINITY);
	}

	@Inject(method = "leashTooFarBehaviour", at = @At("HEAD"), cancellable = true)
	private void neverTooFar(CallbackInfo ci) {
		if (LongLeads.enabled) ci.cancel();
	}
}
