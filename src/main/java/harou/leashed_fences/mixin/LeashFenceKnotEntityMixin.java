package harou.leashed_fences.mixin;

import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import harou.leashed_fences.LeashedFencesMod;
import harou.leashed_fences.api.KnotConnectionAccess;
import harou.leashed_fences.util.KnotConnectionManager;
import harou.leashed_fences.util.KnotInteractionActions;
import harou.leashed_fences.util.KnotInteractionHelper;
import harou.leashed_fences.util.KnotInteractionHelper.HeldEntities;

import java.util.List;

/**
 * Makes LeashKnotEntity implement Leashable interface for temporary player interactions,
 * and adds custom connection system for persistent knot-to-knot connections.
 */
@Mixin(LeashFenceKnotEntity.class)
public abstract class LeashFenceKnotEntityMixin extends BlockAttachedEntity implements Leashable, KnotConnectionAccess {

	public LeashFenceKnotEntityMixin(EntityType<? extends LeashFenceKnotEntity> entityType, Level world) {
		super(entityType, world);
	}
	
	@Unique
	private Leashable.LeashData leashData;
	
	@Unique
	private final KnotConnectionManager connectionManager = new KnotConnectionManager();
	
	@Override
	public KnotConnectionManager leashedFences$getConnectionManager() {
		return connectionManager;
	}

	@Override
	public void tick() {
		// BlockAttachedEntity.tick -> checks every 100 ticks if the attached block still exists
		super.tick();

		LeashFenceKnotEntity self = (LeashFenceKnotEntity)(Object)this;
		
		
		if (self.level() instanceof ServerLevel serverWorld) {
			var leashableKnot = (LeashFenceKnotEntity & Leashable) (Object) self;

			// Handle the vanilla lead of this knot (when a player leads it): the distance check, and getting the
			// lead back after the world was loaded.
			// BlockAttachedEntity.tick() doesn't call super.tick(), which means Entity.tick()'s leash logic wouldn't run
			// and so we must manually call Leashable.tickLeash() here.
			// Not only when isLeashed(): a lead that was just loaded has no holder yet, only the holder's UUID,
			// and it is tickLeash that looks the holder up.
			if (this.leashData != null) {
				Leashable.tickLeash(serverWorld, leashableKnot);

				// When the holder of a loaded lead does not show up, tickLeash drops the lead without telling the
				// knot (onLeashRemoved), which may have nothing left then.
				if (this.leashData == null) {
					KnotInteractionHelper.removeIfUnused(self);
				}
			}

			// Handles removing lead connections when their knots get discarded/killed
			if (this.connectionManager.hasConnections()) {
				KnotConnectionManager.tickLeash(serverWorld, leashableKnot);
			}
		}
		
		// Show which system(s) are active for this knot (debug display)
		if (LeashedFencesMod.SHOW_DEBUG_NAMES) {
			boolean heldByPlayer = leashData != null && leashData.leashHolder != null;
			List<Leashable> vanillaHolding = Leashable.leashableLeashedTo(self);
			int vanillaMobCount = (int) vanillaHolding.stream().filter(l -> !(l instanceof LeashFenceKnotEntity)).count();
			int vanillaKnotCount = (int) vanillaHolding.stream().filter(l -> l instanceof LeashFenceKnotEntity).count();
			int customConnections = connectionManager.getConnectionCount();
			
			StringBuilder name = new StringBuilder();   
			
			// Show vanilla system status
			if (heldByPlayer) {
				var holderName = leashData.leashHolder.getName().getString();
				name.append("H:" + holderName);
			}
			if (vanillaMobCount > 0) {
				if (name.length() > 0) name.append(" | ");
				name.append("V:").append(vanillaMobCount).append("mobs");
			}
			if (vanillaKnotCount > 0) {
				if (name.length() > 0) name.append(" | ");
				name.append("V:").append(vanillaKnotCount).append("knots");
			}
			
			// Show custom system status
			if (customConnections > 0) {
				if (name.length() > 0) name.append(" | ");
				name.append("C:").append(customConnections).append("fences");
			}
			
			if (name.length() == 0) {
				name.append("Empty");
			}
			
			self.setCustomName(Component.nullToEmpty(name.toString()));
			self.setCustomNameVisible(true);
		}
	}

	/**
	 * Override to make LeashKnotEntity saveable.
	 * Vanilla disables saving for knots, but we need them to persist fence-to-fence connections.
	 * An access widener makes this method overridable by removing the final modifier.
	 */
	@Nullable
	@Override
	protected String getEncodeId() {
		LeashFenceKnotEntity self = (LeashFenceKnotEntity)(Object)this;
		return EntityType.getKey(self.getType()).toString();
	}

	@Override
	public Leashable.LeashData getLeashData() {
		return this.leashData;
	}

	@Override
	public void setLeashData(Leashable.LeashData leashData) {
		this.leashData = leashData;
	}

	@Override
	public Vec3 getLeashOffset(float tickProgress) {
		// When this knot is being leashed, attach the lead to the center of the knot
		// This matches the position used by getLeashPos() for consistency
		return new Vec3(0.0, 0.2, 0.0);
	}

	@Override
	public Vec3 getLeashOffset() {
		// When this knot is being leashed, attach the lead to the center of the knot
		return new Vec3(0.0, 0.2, 0.0);
	}

	/**
	 * Inject into "addAdditionalSaveData" to save leash data and custom connections when the knot is saved to NBT.
	 */
	@Inject(method = "addAdditionalSaveData", at = @At("RETURN"))
	private void onAddAdditionalSaveData(ValueOutput view, CallbackInfo ci) {
		// The lead from this knot to a player, the way Vanilla saves the lead of a mob
		this.writeLeashData(view, this.leashData);
		
		// The connections to other knots
		connectionManager.writeToView(view);
	}

	/**
	 * Inject into "readAdditionalSaveData" to load leash data and custom connections when the knot is loaded from NBT.
	 */
	@Inject(method = "readAdditionalSaveData", at = @At("RETURN"))
	private void onReadAdditionalSaveData(ValueInput view, CallbackInfo ci) {
		// Load the leash data using the default Leashable implementation
		this.readLeashData(view);
		
		// Load custom knot-to-knot connections
		connectionManager.readFromView(view);
	}

	/**
	 * In Vanilla Knot is always the holder, and so notifyLeasheeRemoved handles its knot removal.
	 * But with this mod in a knot-to-player connection, the player is the holder. So we need to
	 * also validate in `onLeashRemoved` if the knot should be removed.
	 * @see Leashable#dropLeash
	 * 
	 * @Override
	 */
	public void onLeashRemoved() {
		KnotInteractionHelper.removeIfUnused((LeashFenceKnotEntity)(Object)this);
	}

	/**
	 * Only a player can lead a knot. Without this, Vanilla code that hands the mobs a player leads over to
	 * something else would take the knot along: a modifier click on a mob or a boat would tie the fence to it.
	 *
	 * @Override
	 */
	public boolean canHaveALeashAttachedTo(Entity entity) {
		return entity instanceof Player && this.leashDistanceTo(entity) <= this.leashSnapDistance();
	}

	/**
	 * Vanilla asks this before a modifier click ties the mobs the player leads to the clicked entity
	 * (Entity.interact). A knot has its own handling of every click, and Vanilla's would get in the way: a
	 * modifier click with shears would first tie the player's mobs to the knot, and then cut them loose with
	 * everything else.
	 * Whether a lead can go from the knot to something is {@link #canHaveALeashAttachedTo}.
	 *
	 * @Override
	 */
	public boolean canBeLeashed() {
		return false;
	}

	/**
	 * A knot that is destroyed (punched, fence broken, ...) while a player leads it drops that lead, the same as
	 * a Vanilla boat does. The mobs tied to it and the knots connected to it notice by themselves.
	 */
	@Override
	public void remove(Entity.RemovalReason reason) {
		super.remove(reason);

		if (this.level() instanceof ServerLevel serverWorld && reason.shouldDestroy() && this.isLeashed()) {
			if (serverWorld.getGameRules().get(GameRules.ENTITY_DROPS)) {
				this.dropLeash();
			} else {
				this.removeLeash();
			}
		}
	}

	/**
	 * Inject into "notifyLeasheeRemoved" to prevent knot removal when it's part of fence-to-fence connections.
	 * This is called when an entity that this knot is holding gets unleashed.
	 * 
	 * @see LeashFenceKnotEntity#notifyLeasheeRemoved
	 */
	@Inject(method = "notifyLeasheeRemoved", at = @At("HEAD"), cancellable = true)
	private void onNotifyLeasheeRemoved(Leashable heldLeashable, CallbackInfo ci) {
		KnotInteractionHelper.removeIfUnused((LeashFenceKnotEntity)(Object)this);

		// Cancel vanilla behavior - we've handled it ourselves
		ci.cancel();
	}

	/**
	 * Vanilla stops drawing a knot 32 blocks from the camera. That is fine for a knot that only holds mobs: each
	 * mob draws its own lead. But the lead from a knot to a player, and the lead between two knots, are drawn by
	 * the knot, so they would disappear with it while their other end is right in front of the camera.
	 * A knot with such a lead is drawn as long as the client knows about it.
	 *
	 * This asks for the holder and not isLeashed(): the client only gets the holder's id, and isLeashed() says
	 * no until something has looked the holder up. For a knot that is the drawing this method decides on.
	 *
	 * @see LeashFenceKnotEntity#shouldRenderAtSqrDistance
	 */
	@Inject(method = "shouldRenderAtSqrDistance", at = @At("HEAD"), cancellable = true)
	private void onShouldRenderAtSqrDistance(double distance, CallbackInfoReturnable<Boolean> cir) {
		if (this.getLeashHolder() != null || this.connectionManager.hasConnections()) {
			cir.setReturnValue(true);
		}
	}

	/**
	 * Completely custom interaction logic for knot-to-knot connections.
	 * Preserves vanilla behavior for mobs while adding fence-to-fence support.
	 * 
	 * @see LeashFenceKnotEntity#interact
	 */
	@Inject(method = "interact", at = @At("HEAD"), cancellable = true)
	private void onInteract(Player player, InteractionHand hand, final Vec3 location, CallbackInfoReturnable<InteractionResult> cir) {
		LeashFenceKnotEntity knot = (LeashFenceKnotEntity)(Object)this;

		// Only on server side
		if (knot.level().isClientSide()) {
			return;
		}

		if (player.getItemInHand(hand).is(Items.SHEARS)) {
			return;
		}

		// Collect ALL entities held by player
		HeldEntities held = new HeldEntities(player);

		List<Leashable> mobsOnKnot = Leashable.leashableLeashedTo(knot);
		var playerHoldsThisKnot = KnotInteractionHelper.isHoldingEntity(held, knot);

		if (held.isEmpty()) {
			if (!mobsOnKnot.isEmpty() && !player.isSecondaryUseActive()) {
				cir.setReturnValue(KnotInteractionActions.passMobsFromKnotToPlayer(player, knot, mobsOnKnot));
				return;
			} else if (KnotInteractionHelper.hasLeadItem(player)) {
				cir.setReturnValue(KnotInteractionActions.connectKnotToPlayer(player, knot));
				return;
			} else if (this.connectionManager.hasConnections()) { 
				cir.setReturnValue(KnotInteractionActions.passKnotsFromKnotToPlayer(player, knot));
				return;
			} else {
				cir.setReturnValue(InteractionResult.PASS);
				return;
			}
		} else if (playerHoldsThisKnot) {            
			cir.setReturnValue(KnotInteractionActions.dropKnotToPlayerConnection(player, knot));
			return;
		} else {
			var result = KnotInteractionActions.passLeadsFromPlayerToKnot(player, knot);
			cir.setReturnValue(result);
			return;
		}
	}
}

