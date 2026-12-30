package harou.leashed_fences.util;

import harou.leashed_fences.util.KnotInteractionHelper.HeldEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;

/**
 * What the client answers for a right-click, before the server has acted on it.
 *
 * The client's answer decides what is sent to the server: SUCCESS ends the click, PASS goes on to the next step
 * (the held item, then the other hand). A wrong answer here does not change what the server does with a click,
 * it changes which clicks the server gets.
 *
 * Kept apart from the mixins so the game tests can ask for the same answers.
 */
public class ClickPrediction {
	/**
	 * A fence clicked, the fence's own interaction (no item involved).
	 *
	 * Only claim the click when the server will act on it (the player leads something). Otherwise the click has to
	 * go on, or a lead in the off-hand would never be used. Claiming it then also matters: a second click from an
	 * off-hand lead would start a new lead right after tying.
	 */
	public static InteractionResult fenceWithoutItem(Player player) {
		return new HeldEntities(player).isEmpty() ? InteractionResult.PASS : InteractionResult.SUCCESS;
	}

	/**
	 * A lead used on a fence.
	 *
	 * The server does something with it in every case but one: the click would connect the fence's knot to the
	 * player, and that knot can't take a new lead (see {@link KnotInteractionActions#canConnectKnotToPlayer}).
	 * This follows the same order as LeadItemMixin.
	 */
	public static InteractionResult leadOnFence(Player player, Level level, BlockPos pos) {
		LeashFenceKnotEntity knot = LeashFenceKnotEntity.getKnot(level, pos).orElse(null);
		if (knot == null) {
			return InteractionResult.SUCCESS;
		}

		HeldEntities held = new HeldEntities(player);
		boolean dropsOwnLead = KnotInteractionHelper.isHoldingEntity(held, knot);
		boolean connects = held.isEmpty() || (player.isShiftKeyDown() && !dropsOwnLead);

		return connects && !KnotInteractionActions.canConnectKnotToPlayer(player, knot)
			? InteractionResult.PASS
			: InteractionResult.SUCCESS;
	}
}
