package harou.leashed_fences.test;

import harou.leashed_fences.util.ClickPrediction;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Does a right-click the way the game does, without a client.
 *
 * A right-click has two halves. The client walks through the possible interactions (Minecraft.startUseItem and
 * MultiPlayerGameMode.performUseItemOn) and sends each one it tries to the server, until one of them claims the
 * click. The server then handles each one it was sent, with its own copy of the same order.
 *
 * Here the client half is a copy of that vanilla code, cut down to what a click on a fence or a knot needs:
 * no swing animation, cooldowns, spectator mode, world border or packets. The server half is the real thing.
 *
 * When updating to a new Minecraft version, compare {@link #clientPass} and {@link #clientUseItemOn} with those
 * two vanilla methods.
 */
public class ClickDriver {
	private enum Kind { BLOCK, ENTITY, ITEM }

	/** One interaction the client tried, and so sent to the server, with the client's own answer for it. */
	private record Sent(Kind kind, InteractionHand hand, InteractionResult clientResult) {}

	public static void rightClickFence(ServerPlayer player, BlockPos pos) {
		for (Sent sent : clientPass(player, pos)) {
			ItemStack stack = player.getItemInHand(sent.hand());
			if (sent.kind() == Kind.BLOCK) {
				BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false);
				InteractionResult serverResult = player.gameMode.useItemOn(player, player.level(), stack, sent.hand(), hit);

				// The two sides have to agree on whether this click did something. If the client says yes and the
				// server does nothing, the player sees a hand swing for nothing. The other way round, the client
				// goes on and sends the next interaction as well, so one click can do two things.
				if (sent.clientResult().consumesAction() != serverResult.consumesAction()) {
					throw new IllegalStateException("client and server disagree on the " + sent.hand() + " click: client "
						+ sent.clientResult() + ", server " + serverResult);
				}
			} else if (!stack.isEmpty()) {
				player.gameMode.useItem(player, player.level(), stack, sent.hand());
			}
		}
	}

	public static void rightClickKnot(ServerPlayer player, LeashFenceKnotEntity knot) {
		for (Sent sent : clientPass(player, null)) {
			if (sent.kind() == Kind.ENTITY && !knot.isRemoved()) {
				player.interactOn(knot, sent.hand(), Vec3.ZERO);
			}
		}
	}

	/**
	 * Copy of Minecraft.startUseItem: which interactions the client tries, in order.
	 * All of it is decided on the state before the click: the server has not answered yet.
	 * A null fence is a click on a knot.
	 */
	private static List<Sent> clientPass(ServerPlayer player, @Nullable BlockPos fence) {
		List<Sent> sent = new ArrayList<>();

		for (InteractionHand hand : InteractionHand.values()) {
			ItemStack stack = player.getItemInHand(hand);
			checkSupported(stack);

			if (fence == null) {
				sent.add(new Sent(Kind.ENTITY, hand, InteractionResult.SUCCESS));
				// The mod leaves the knot's client side to vanilla, and LeashFenceKnotEntity.interact answers
				// SUCCESS on the client for every click. So the off-hand is never tried on a knot.
				return sent;
			}

			InteractionResult result = clientUseItemOn(player, hand, stack, fence);
			sent.add(new Sent(Kind.BLOCK, hand, result));
			if (result instanceof InteractionResult.Success || result instanceof InteractionResult.Fail) {
				return sent;
			}

			if (!stack.isEmpty()) {
				// Using a lead, a stick or shears in the air does nothing (Item.use), so the click goes on
				sent.add(new Sent(Kind.ITEM, hand, InteractionResult.PASS));
			}
		}

		return sent;
	}

	/**
	 * Copy of MultiPlayerGameMode.performUseItemOn, for a fence: the block first, then the item on the block.
	 */
	private static InteractionResult clientUseItemOn(ServerPlayer player, InteractionHand hand, ItemStack stack, BlockPos fence) {
		boolean haveSomethingInOurHands = !player.getMainHandItem().isEmpty() || !player.getOffhandItem().isEmpty();
		boolean suppressUsingBlock = player.isSecondaryUseActive() && haveSomethingInOurHands;

		if (!suppressUsingBlock) {
			// A fence has no interaction with an item (BlockBehaviour.useItemOn asks for the empty hand one),
			// and the empty hand interaction is only tried for the main hand
			if (hand == InteractionHand.MAIN_HAND) {
				InteractionResult use = ClickPrediction.fenceWithoutItem(player);
				if (use.consumesAction()) {
					return use;
				}
			}
		}

		if (stack.is(Items.LEAD)) {
			return ClickPrediction.leadOnFence(player, player.level(), fence);
		}

		// A stick or shears do nothing on a fence (Item.useOn, ShearsItem.useOn)
		return InteractionResult.PASS;
	}

	/**
	 * The copy above only knows what these items answer on the client.
	 */
	private static void checkSupported(@Nullable ItemStack stack) {
		if (!stack.isEmpty() && !stack.is(Items.LEAD) && !stack.is(Items.STICK) && !stack.is(Items.SHEARS)) {
			throw new IllegalArgumentException("ClickDriver does not know the client side of " + stack);
		}
	}
}
