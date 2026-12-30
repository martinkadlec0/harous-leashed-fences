package harou.leashed_fences.mixin;

import harou.leashed_fences.util.ClickPrediction;
import harou.leashed_fences.util.KnotInteractionActions;
import harou.leashed_fences.util.KnotInteractionHelper;
import harou.leashed_fences.util.KnotInteractionHelper.HeldEntities;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.CrossCollisionBlock;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Intercepts FenceBlock interactions to handle custom knot-to-knot connections
 * while preserving vanilla mob-to-fence behavior.
 */
@Mixin(FenceBlock.class)
public abstract class FenceBlockMixin extends CrossCollisionBlock {

	public FenceBlockMixin(Properties settings) {
		super(4.0F, 16.0F, 4.0F, 16.0F, 24.0F, settings);
	}
	
	/**
	 * Replace interactions with FenceBlock
	 * 
	 * @see FenceBlock#useWithoutItem
	 */
	@Inject(method = "useWithoutItem", at = @At("HEAD"), cancellable = true)
	private void onUseWithoutItem(BlockState state, Level world, BlockPos pos, Player player, BlockHitResult hit, CallbackInfoReturnable<InteractionResult> cir) {
		if (world.isClientSide()) {
			cir.setReturnValue(ClickPrediction.fenceWithoutItem(player));
			return;
		}

		HeldEntities held = new HeldEntities(player);

		if (held.isEmpty()) {
			// Player picks up mobs only when interacting directly with a Knot
			cir.setReturnValue(InteractionResult.PASS);
			return;
		}

		LeashFenceKnotEntity knot = LeashFenceKnotEntity.getKnot(world, pos).orElse(null);

		if (knot != null && KnotInteractionHelper.isHoldingEntity(held, knot)) {
			cir.setReturnValue(KnotInteractionActions.dropKnotToPlayerConnection(player, knot));
			return;
		}

		if (knot == null) {
			knot = LeashFenceKnotEntity.createKnot(world, pos);
		}

		cir.setReturnValue(KnotInteractionActions.passLeadsFromPlayerToKnot(player, knot));
	}

	/**
	 * BlockAttachedEntity.tick checks every 100 ticks if the block still exists, resulting in the knot floating in the air for up to 5s.
	 * This code should remove the knot instantly instead.
	 * 
	 * @see BlockBehaviour#affectNeighborsAfterRemoval
	 */
	@Override
	protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel world, BlockPos pos, boolean moved) {
		// Another fence took its place: the knot still has a fence
		if (world.getBlockState(pos).is(BlockTags.FENCES)) {
			return;
		}

		LeashFenceKnotEntity.getKnot(world, pos).ifPresent(knot -> {
			knot.discard();
			knot.dropItem(world, null);
		});
	}
}

