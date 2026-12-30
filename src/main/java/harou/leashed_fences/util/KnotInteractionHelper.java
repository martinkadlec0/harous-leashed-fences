package harou.leashed_fences.util;

import harou.leashed_fences.api.KnotConnectionAccess;
import harou.leashed_fences.mixin.LevelEntitiesAccessor;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.util.AbortableIterationConsumer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.LeadItem;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.gameevent.GameEvent;

/**
 * Helper class for handling knot interaction logic and transitions between vanilla and custom systems.
 */
public class KnotInteractionHelper {
	
	/**
	 * Information about what entities a player is holding.
	 *
	 * Mobs are found the way vanilla finds them, in the area around the holder (Leashable.leashableLeashedTo).
	 * That is not enough for knots: a mob follows its holder, a knot stays on its fence, and with a mod that stops
	 * leads from breaking the holder can walk any distance away from it. So knots are looked for among all
	 * loaded entities.
	 */
	public static class HeldEntities {
		public final List<Leashable> all;
		public final List<Leashable> mobs;
		public final List<LeashFenceKnotEntity> knots;
		public final boolean hasMobs;
		public final boolean hasKnots;
		
		public HeldEntities(Entity entity) {
			List<Leashable> all = new ArrayList<>(Leashable.leashableLeashedTo(entity));
			var loadedEntities = ((LevelEntitiesAccessor) entity.level()).leashedFences$getEntities();
			loadedEntities.get(EntityTypeTest.forClass(LeashFenceKnotEntity.class), AbortableIterationConsumer.forConsumer(knot -> {
				Leashable leashable = (Leashable) knot;
				if (leashable.getLeashHolder() == entity && !all.contains(leashable)) {
					all.add(leashable);
				}
			}));

			this.all = all;
			this.mobs = all.stream()
				.filter(l -> !(l instanceof LeashFenceKnotEntity)).toList();
			this.knots = all.stream()
				.filter(l -> l instanceof LeashFenceKnotEntity).map(l -> (LeashFenceKnotEntity) l).toList();
			this.hasMobs = !mobs.isEmpty();
			this.hasKnots = !knots.isEmpty();
		}
		
		public boolean isEmpty() {
			return all.isEmpty();
		}
	}
	
	/**
	 * Check if player has a lead item in either hand.
	 */
	public static boolean hasLeadItem(Player player) {
		return player.getMainHandItem().getItem() instanceof LeadItem || 
			   player.getOffhandItem().getItem() instanceof LeadItem;
	}
	
	/**
	 * Consume one lead from player's hand (tries main hand first, then offhand).
	 * Only consumes if player is not in creative mode.
	 */
	public static void consumeLead(Player player) {
		if (player.getAbilities().instabuild) {
			return;
		}
		
		if (player.getMainHandItem().getItem() instanceof LeadItem) {
			player.getMainHandItem().shrink(1);
		} else if (player.getOffhandItem().getItem() instanceof LeadItem) {
			player.getOffhandItem().shrink(1);
		}
	}
	
	/**
	 * Check if a player holds the lead of this knot.
	 * A knot has one lead of its own, so a player can't take it while another player holds it. Vanilla refuses
	 * the same for a mob another player leads (Entity.interact).
	 */
	public static boolean isLedByPlayer(LeashFenceKnotEntity knot) {
		return ((Leashable) knot).getLeashHolder() instanceof Player;
	}

	/**
	 * Check if a knot should be removed (has no connections of any type).
	 */
	public static boolean shouldRemoveKnot(LeashFenceKnotEntity knot) {
		// Check vanilla connections
		boolean hasVanillaConnections = !Leashable.leashableLeashedTo(knot).isEmpty();
		
		// Check if being held by player
		boolean isBeingLeashed = false;
		if (knot instanceof Leashable leashable) {
			isBeingLeashed = leashable.isLeashed();
		}
		
		// Check custom connections
		boolean hasCustomConnections = false;
		if (knot instanceof KnotConnectionAccess access) {
			hasCustomConnections = access.leashedFences$getConnectionManager().hasConnections();
		}
		
		return !hasVanillaConnections && !isBeingLeashed && !hasCustomConnections;
	}
	
	/**
	 * Create custom connections between held knots and target knot.
	 * Returns true if at least one connection was created.
	 */
	public static boolean createCustomConnections(
		HeldEntities held, 
		LeashFenceKnotEntity targetKnot, 
		Player player
	) {
		boolean createdConnection = false;

		for (LeashFenceKnotEntity heldKnot : held.knots) {
			if (KnotConnectionManager.createConnection(heldKnot, targetKnot)) {
				// TRANSITION: Remove vanilla Leashable connection (without dropping lead - we're consuming it)
				((Leashable) heldKnot).removeLeash();
				createdConnection = true;
			} else {
				// Connection already exists - drop the held knot
				((Leashable) heldKnot).dropLeash(); // Drop the lead this time
			}
		}
		
		return createdConnection;
	}

	/**
	 * Create vanilla connections between held mobs and target knot.
	 * Returns true if at least one connection was created.
	 * This is a ~replacment for LeadItem.attachHeldMobsToBlock
	 */
	public static boolean createVanillaConnections(
		HeldEntities held, 
		LeashFenceKnotEntity targetKnot, 
		Player player
	) {
		boolean createdConnection = false;
		
		for (Leashable heldLeashable : held.mobs) {
			if (heldLeashable.canHaveALeashAttachedTo(targetKnot)) {
				// No need to detach from player as there can be only one holder
				heldLeashable.setLeashedTo(targetKnot, true);
				createdConnection = true;
			}
		}
		
		return createdConnection;
	}
	
	/**
	 * Check if a specific entity is being held by the player.
	 */
	public static boolean isHoldingEntity(HeldEntities held, Entity entity) {
		for (Leashable leashable : held.all) {
			if (leashable instanceof Entity e && e == entity) {
				return true;
			}
		}
		return false;
	}
	
	/**
	 * Discard all custom connections from a knot and drop leads on ground.
	 * Also removes connected knots if they have no remaining connections.
	 */
	public static boolean discardCustomConnections(LeashFenceKnotEntity knot, Entity player) {
		if (!(knot instanceof KnotConnectionAccess access)) {
			return false;
		}
		
		KnotConnectionManager manager = access.leashedFences$getConnectionManager();
		boolean clearedConnections = manager.clearAllConnections(knot, true);

		if (clearedConnections) {
			knot.gameEvent(GameEvent.BLOCK_DETACH, player);
		}

		return clearedConnections;
	}
	
	/**
	 * Pick up custom connections and transition them to vanilla system (player holds the leads).
	 * A connection whose other knot is too far from the player for a lead stays as it is, the same way vanilla
	 * leaves a mob on the knot when it is too far to be handed over. So does one whose other knot a player
	 * already leads.
	 * @return true if at least one connection was picked up
	 */
	public static boolean pickupCustomConnections(LeashFenceKnotEntity knot, Entity player) {
		if (!(knot instanceof KnotConnectionAccess access)) {
			return false;
		}
		
		KnotConnectionManager manager = access.leashedFences$getConnectionManager();
		List<LeashFenceKnotEntity> connectedKnots = manager.getConnectedKnots(knot);

		boolean pickedUp = false;

		for (LeashFenceKnotEntity connectedKnot : connectedKnots) {
			Leashable leashable = (Leashable) connectedKnot;
			if (isLedByPlayer(connectedKnot) || !leashable.canHaveALeashAttachedTo(player)) {
				continue;
			}

			// Add knot-player connection first to avoid removing knot
			leashable.setLeashedTo(player, true);

			// Remove knot-to-knot connections player picked up
			KnotConnectionManager.removeConnection(knot, connectedKnot, false);
			pickedUp = true;
		}

		if (pickedUp) {
			knot.gameEvent(GameEvent.BLOCK_DETACH, player);
		}

		return pickedUp;
	}
}

