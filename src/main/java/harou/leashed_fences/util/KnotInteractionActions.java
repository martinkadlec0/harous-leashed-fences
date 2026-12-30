package harou.leashed_fences.util;

import harou.leashed_fences.util.KnotInteractionHelper.HeldEntities;
import java.util.List;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.gameevent.GameEvent;

public class KnotInteractionActions {
	/**
	 * Check if a new lead can go from this knot to the player: no player leads the knot yet, and it is close enough.
	 */
	public static boolean canConnectKnotToPlayer(Player player, LeashFenceKnotEntity knot) {
		return !KnotInteractionHelper.isLedByPlayer(knot)
			&& player.distanceToSqr(knot) <= 100.0; // 10 blocks squared (same as vanilla)
	}

	public static InteractionResult connectKnotToPlayer(Player player, LeashFenceKnotEntity knot) {
		if (canConnectKnotToPlayer(player, knot)) {
			KnotInteractionHelper.consumeLead(player);
			((Leashable)knot).setLeashedTo(player, true);
			knot.gameEvent(GameEvent.BLOCK_ATTACH, player);
			knot.playSound(SoundEvents.LEAD_TIED);
			return InteractionResult.SUCCESS;
		}

		// The knot may have been made for this click
		KnotInteractionHelper.removeIfUnused(knot);
		return InteractionResult.PASS;
	}

	public static InteractionResult dropKnotToPlayerConnection(Player player, LeashFenceKnotEntity knot) {
		// The same as Vanilla does for a mob: in creative mode no lead was used up, so none comes back
		if (player.hasInfiniteMaterials()) {
			((Leashable)knot).removeLeash();
		} else {
			((Leashable)knot).dropLeash();
		}
		knot.gameEvent(GameEvent.BLOCK_DETACH, player);
		knot.playSound(SoundEvents.LEAD_UNTIED);
		return InteractionResult.SUCCESS_SERVER;
	}

	/**
	 * Ties everything the player leads to the knot. The knot can be a new one: it is removed again when nothing
	 * could be tied to it (everything too far away), the same as Vanilla does.
	 */
	public static InteractionResult passLeadsFromPlayerToKnot(Player player, LeashFenceKnotEntity knot) {
		HeldEntities held = new HeldEntities(player);

		boolean newCustomConnection = KnotInteractionHelper.createCustomConnections(
			held, knot, player
		);
		boolean newVanillaConnection = KnotInteractionHelper.createVanillaConnections(
			held, knot, player
		);

		if (newVanillaConnection || newCustomConnection) {
			knot.gameEvent(GameEvent.BLOCK_ATTACH, player);
			knot.playSound(SoundEvents.LEAD_TIED);
		}
		
		KnotConnectionManager.getManager(knot).checkDistance(knot);
		KnotInteractionHelper.removeIfUnused(knot);
		
		return InteractionResult.SUCCESS_SERVER;
	}

	/**
	 * Hands the mobs of the knot over to the player. A mob that is too far from the player stays on the knot.
	 */
	public static InteractionResult passMobsFromKnotToPlayer(Player player, LeashFenceKnotEntity knot, List<Leashable> mobs) {
		boolean pickedUp = false;

		for (Leashable leashable : mobs) {
			if (leashable.canHaveALeashAttachedTo(player)) {
				leashable.setLeashedTo(player, true);
				pickedUp = true;
			}
		}

		if (!pickedUp) {
			return InteractionResult.PASS;
		}

		knot.playSound(SoundEvents.LEAD_UNTIED);
		return InteractionResult.SUCCESS_SERVER;
	}

	public static InteractionResult passKnotsFromKnotToPlayer(Player player, LeashFenceKnotEntity knot) {
		if (!player.isShiftKeyDown()) {
			if (!KnotInteractionHelper.pickupCustomConnections(knot, player)) {
				return InteractionResult.PASS;
			}
			knot.playSound(SoundEvents.LEAD_UNTIED);
		} else {
			if (!KnotInteractionHelper.discardCustomConnections(knot, player)) {
				return InteractionResult.PASS;
			}
			knot.playSound(SoundEvents.LEAD_UNTIED);
		}
		return InteractionResult.SUCCESS_SERVER;
	}
}
