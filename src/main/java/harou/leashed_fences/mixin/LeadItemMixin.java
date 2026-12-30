package harou.leashed_fences.mixin;

import harou.leashed_fences.util.ClickPrediction;
import harou.leashed_fences.util.KnotInteractionActions;
import harou.leashed_fences.util.KnotInteractionHelper;
import harou.leashed_fences.util.KnotInteractionHelper.HeldEntities;

import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.LeadItem;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Modifies LeadItem to support creating knot-to-knot connections when clicking on fence blocks.
 * Most of the interaction logic is in LeashFenceKnotEntityMixin.
 */
@Mixin(LeadItem.class)
public class LeadItemMixin {

	/**
	 * Injects into useOn to replace interactions.
	 * Handles clicking on fence blocks (NOT the knot entity itself) with a lead.
	 * 
	 * @see LeadItem#useOn
	 */
	@Inject(method = "useOn", at = @At("HEAD"), cancellable = true)
	private void onUseOn(UseOnContext context, CallbackInfoReturnable<InteractionResult> cir) {
		Player player = context.getPlayer();
		Level world = context.getLevel();
		BlockPos pos = context.getClickedPos();
		BlockState blockState = world.getBlockState(pos);

		// Only handle fences
		if (!blockState.is(BlockTags.FENCES)) {
			return;
		}

		// Not used by a player: left to Vanilla, which does nothing
		if (player == null) {
			return;
		}

		// Only server side
		if (world.isClientSide()) {
			cir.setReturnValue(ClickPrediction.leadOnFence(player, world, pos));
			return;
		}
		
		HeldEntities held = new HeldEntities(player);
		LeashFenceKnotEntity knot = LeashFenceKnotEntity.getKnot(world, pos).orElse(null);

		if (knot != null && KnotInteractionHelper.isHoldingEntity(held, knot)) {
			cir.setReturnValue(KnotInteractionActions.dropKnotToPlayerConnection(player, knot));
			return;
		}

		if (knot == null) {
			knot = LeashFenceKnotEntity.createKnot(world, pos);
		}

		// With nothing to tie, or with the modifier key, the lead in the hand starts a new lead from the fence
		cir.setReturnValue(held.isEmpty() || player.isShiftKeyDown()
			? KnotInteractionActions.connectKnotToPlayer(player, knot)
			: KnotInteractionActions.passLeadsFromPlayerToKnot(player, knot));
	}
}

