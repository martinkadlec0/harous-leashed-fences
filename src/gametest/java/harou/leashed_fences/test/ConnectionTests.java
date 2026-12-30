package harou.leashed_fences.test;

import harou.leashed_fences.util.KnotConnectionManager;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * What happens to knots, their leads and their connections outside of a plain click: fence connections over a long
 * distance, a knot whose other end can't be found, saving and loading, a knot that is destroyed.
 *
 * A lead normally breaks at 12 blocks. Mods that make leads unbreakable remove that limit ({@link LongLeads} does
 * the same here), and then the two knots of a connection can be so far apart that one is loaded and the other is
 * not.
 *
 * A knot only gives up on a missing knot once the place where that knot should be is loaded, and next to a
 * freshly placed test that takes a few ticks. So the tests wait first.
 */
public class ConnectionTests {
	private static final BlockPos TARGET_FENCE = new BlockPos(1, 1, 1);
	private static final BlockPos NEAR_FENCE = new BlockPos(1, 1, 5);
	/** Further from the target fence, and from the player, than a lead reaches (12) or held leads are looked for (16). */
	private static final BlockPos FAR_FENCE = new BlockPos(1, 25, 1);

	/** With no length limit, a knot the player leads from far away is tied to the fence, and the connection stays. */
	@GameTest(maxTicks = 200)
	public void farKnotIsTiedWithoutLengthLimit(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			LongLeads.enabled = true;
			LeashFenceKnotEntity farKnot = scene.ledFarKnot();

			ClickDriver.rightClickFence(scene.player, helper.absolutePos(TARGET_FENCE));

			LeashFenceKnotEntity knot = scene.knotAt(TARGET_FENCE);
			scene.check(knot != null, "the clicked fence has a knot");
			if (knot == null) return;

			knot.tick();
			farKnot.tick();
			scene.check(scene.connected(knot, farKnot), "the two knots are connected");
			scene.check(((Leashable) farKnot).getLeashHolder() == null, "the player no longer leads the far knot");
			scene.check(scene.droppedLeads() == 0, "no lead is dropped");
		}));
	}

	/** With the normal limit, the same click makes a lead that is too long: it breaks and drops. */
	@GameTest(maxTicks = 200)
	public void farKnotIsDroppedWithLengthLimit(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			LeashFenceKnotEntity farKnot = scene.ledFarKnot();

			ClickDriver.rightClickFence(scene.player, helper.absolutePos(TARGET_FENCE));

			scene.check(farKnot.isRemoved(), "the far knot is removed");
			scene.check(scene.knotAt(TARGET_FENCE) == null, "the clicked fence has no knot");
			scene.check(scene.droppedLeads() == 1, "one lead is dropped");
		}));
	}

	/** The other knot is in a place that is not loaded: the connection waits for it. */
	@GameTest(maxTicks = 200)
	public void connectionToUnloadedKnotIsKept(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			LeashFenceKnotEntity knot = scene.createKnot(TARGET_FENCE);
			BlockPos unloaded = helper.absolutePos(TARGET_FENCE).offset(100_000, 0, 0);
			scene.load(knot, saved(UUID.randomUUID(), unloaded));

			knot.tick();

			scene.check(!knot.isRemoved(), "the knot is still there");
			scene.check(KnotConnectionManager.getManager(knot).hasConnections(), "the connection is still there");
			scene.check(scene.droppedLeads() == 0, "no lead is dropped");
		}));
	}

	/** The other knot's place is loaded and the knot is not there: it is gone, the lead drops. */
	@GameTest(maxTicks = 200)
	public void connectionToMissingKnotIsRemoved(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			LeashFenceKnotEntity knot = scene.createKnot(TARGET_FENCE);
			scene.load(knot, saved(UUID.randomUUID(), helper.absolutePos(NEAR_FENCE)));

			knot.tick();

			scene.check(knot.isRemoved(), "the knot is removed");
			scene.check(scene.droppedLeads() == 1, "one lead is dropped");
		}));
	}

	/** A connection saved by a version of the mod that did not store where the other knot is. */
	@GameTest(maxTicks = 200)
	public void connectionWithoutPositionToMissingKnotIsRemoved(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			LeashFenceKnotEntity knot = scene.createKnot(TARGET_FENCE);
			scene.load(knot, saved(UUID.randomUUID(), null));

			knot.tick();

			scene.check(knot.isRemoved(), "the knot is removed");
			scene.check(scene.droppedLeads() == 1, "one lead is dropped");
		}));
	}

	/** The other knot is there but has removed its side already (and dropped the lead then): no second lead. */
	@GameTest(maxTicks = 200)
	public void oneSidedConnectionIsRemovedWithoutLead(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			LeashFenceKnotEntity knot = scene.createKnot(TARGET_FENCE);
			LeashFenceKnotEntity other = scene.createKnot(NEAR_FENCE);
			scene.load(knot, saved(other.getUUID(), null));

			knot.tick();

			scene.check(knot.isRemoved(), "the knot is removed");
			scene.check(scene.droppedLeads() == 0, "no lead is dropped");
		}));
	}

	/** A saved connection keeps the list older versions of the mod read, and gets the other knot's fence next to it. */
	@GameTest(maxTicks = 200)
	public void connectionIsSavedWithPosition(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			LeashFenceKnotEntity knot = scene.createKnot(TARGET_FENCE);
			LeashFenceKnotEntity other = scene.createKnot(NEAR_FENCE);
			KnotConnectionManager.createConnection(knot, other);

			TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, helper.getLevel().registryAccess());
			KnotConnectionManager.getManager(knot).writeToView(output);
			CompoundTag written = output.buildResult();

			scene.check(written.equals(saved(other.getUUID(), other.getPos())), "saved as " + saved(other.getUUID(), other.getPos()) + " (is " + written + ")");

			// Loaded from an old save, the fence is filled in once the other knot is seen
			scene.load(knot, saved(other.getUUID(), null));
			knot.tick();
			TagValueOutput second = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, helper.getLevel().registryAccess());
			KnotConnectionManager.getManager(knot).writeToView(second);
			scene.check(second.buildResult().equals(written), "an old save gets the fence added");
		}));
	}

	/**
	 * A knot that something leads is saved with that lead. After loading, the lead is back as soon as the holder
	 * is found (Vanilla does the same for a mob).
	 */
	@GameTest(maxTicks = 200)
	public void ledKnotIsLedAgainAfterLoad(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			LeashFenceKnotEntity knot = scene.createKnot(TARGET_FENCE);
			Entity holder = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(3.5, 1, 3.5));
			((Leashable) knot).setLeashedTo(holder, true);

			scene.saveAndLoad(knot);
			knot.tick();

			scene.check(!knot.isRemoved(), "the knot is still there");
			scene.check(((Leashable) knot).getLeashHolder() == holder, "the knot is led by its holder again");
			scene.check(scene.droppedLeads() == 0, "no lead is dropped");
		}));
	}

	/** The holder does not show up after loading: the lead drops (Vanilla waits 5 seconds), and the knot goes with it. */
	@GameTest(maxTicks = 200)
	public void ledKnotDropsLeadWhenHolderIsGoneAfterLoad(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			LeashFenceKnotEntity knot = scene.createKnot(TARGET_FENCE);
			Entity holder = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(3.5, 1, 3.5));
			((Leashable) knot).setLeashedTo(holder, true);

			scene.saveAndLoad(knot);
			holder.discard();
			knot.tick();
			scene.check(!knot.isRemoved() && scene.droppedLeads() == 0, "the knot waits for its holder at first");

			knot.tickCount = 101;
			knot.tick();

			scene.check(knot.isRemoved(), "the knot is removed");
			scene.check(scene.droppedLeads() == 1, "one lead is dropped");
		}));
	}

	/** Nothing the player leads can be tied to the fence (too far away): no knot is left on it, and no sound plays. */
	@GameTest(maxTicks = 200)
	public void nothingToTieLeavesNoKnot(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			// Further from the fence than a lead reaches
			Mob mob = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(11.5, 1, 11.5));
			mob.setLeashedTo(scene.player, true);
			SoundRecorder.clear();

			ClickDriver.rightClickFence(scene.player, helper.absolutePos(TARGET_FENCE));

			scene.check(scene.knotAt(TARGET_FENCE) == null, "the clicked fence has no knot");
			scene.check(mob.getLeashHolder() == scene.player, "the player still leads the mob");
			scene.check(SoundRecorder.played().isEmpty(), "no sound is played (is " + SoundRecorder.played() + ")");
		}));
	}

	/** A knot the player leads is punched: the lead drops. */
	@GameTest(maxTicks = 200)
	public void ledKnotDropsLeadWhenPunched(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			LeashFenceKnotEntity knot = scene.ledKnot(TARGET_FENCE, scene.player);

			knot.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(scene.player), 1.0F);

			scene.check(knot.isRemoved(), "the knot is removed");
			scene.check(scene.droppedLeads() == 1, "one lead is dropped");
		}));
	}

	/** The fence of a knot the player leads is broken: the knot goes at once, and the lead drops. */
	@GameTest(maxTicks = 200)
	public void ledKnotDropsLeadWhenFenceIsBroken(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			LeashFenceKnotEntity knot = scene.ledKnot(TARGET_FENCE, scene.player);

			helper.setBlock(TARGET_FENCE, Blocks.AIR);

			scene.check(knot.isRemoved(), "the knot is removed");
			scene.check(scene.droppedLeads() == 1, "one lead is dropped");
		}));
	}

	/** Another fence takes the place of the knot's fence: the knot stays. */
	@GameTest(maxTicks = 200)
	public void knotStaysWhenFenceIsReplacedByFence(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			LeashFenceKnotEntity knot = scene.ledKnot(TARGET_FENCE, scene.player);

			helper.setBlock(TARGET_FENCE, Blocks.SPRUCE_FENCE);

			scene.check(!knot.isRemoved(), "the knot is still there");
			scene.check(scene.droppedLeads() == 0, "no lead is dropped");
		}));
	}

	/** A modifier click on a mob ties the mobs the player leads to it (Vanilla). A led knot is not one of them. */
	@GameTest(maxTicks = 200)
	public void ledKnotIsNotTiedToMob(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			LeashFenceKnotEntity knot = scene.ledKnot(TARGET_FENCE, scene.player);
			Mob mob = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(3.5, 1, 2.5));

			scene.player.setShiftKeyDown(true);
			scene.player.interactOn(mob, InteractionHand.MAIN_HAND, Vec3.ZERO);
			scene.player.setShiftKeyDown(false);

			scene.check(((Leashable) knot).getLeashHolder() == scene.player, "the player still leads the knot");
		}));
	}

	/** Shears cut what is on the knot, with or without the modifier key. What the player leads stays with the player. */
	@GameTest(maxTicks = 200)
	public void shearsLeaveThePlayersMobAlone(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			for (boolean sneak : List.of(false, true)) {
				LeashFenceKnotEntity knot = scene.createKnot(TARGET_FENCE);
				Mob onKnot = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(2.5, 1, 3.5));
				onKnot.setLeashedTo(knot, true);
				Mob led = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(3.5, 1, 2.5));
				led.setLeashedTo(scene.player, true);
				scene.player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.SHEARS));

				scene.player.setShiftKeyDown(sneak);
				ClickDriver.rightClickKnot(scene.player, knot);
				scene.player.setShiftKeyDown(false);

				String click = sneak ? "modifier click: " : "click: ";
				scene.check(!onKnot.isLeashed(), click + "the knot's mob is cut loose");
				scene.check(led.getLeashHolder() == scene.player, click + "the player still leads their mob");
				scene.check(scene.droppedLeads() == 1, click + "one lead is dropped (is " + scene.droppedLeads() + ")");

				onKnot.discard();
				led.discard();
				scene.discardItems();
			}

			scene.player.getInventory().clearContent();
		}));
	}

	/** In creative mode a lead from a knot uses up no lead, so dropping it gives none (Vanilla: the same for a mob). */
	@GameTest(maxTicks = 200)
	public void creativePlayerGetsNoLeadBack(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> new Scene(helper).run(scene -> {
			ServerPlayer creative = (ServerPlayer) helper.makeMockServerPlayer(GameType.CREATIVE);
			creative.setPos(scene.player.getX(), scene.player.getY(), scene.player.getZ());
			LeashFenceKnotEntity knot = scene.ledKnot(TARGET_FENCE, creative);

			ClickDriver.rightClickKnot(creative, knot);

			scene.check(knot.isRemoved(), "the knot is removed");
			scene.check(scene.droppedLeads() == 0, "no lead is dropped");
		}));
	}

	/** What a knot saves for one connection. Without the fence: what older versions of the mod saved. */
	private static CompoundTag saved(UUID uuid, @Nullable BlockPos pos) {
		CompoundTag tag = new CompoundTag();
		tag.store("KnotConnections", UUIDUtil.CODEC_SET, Set.of(uuid));

		if (pos != null) {
			CompoundTag entry = new CompoundTag();
			entry.store("UUID", UUIDUtil.CODEC, uuid);
			entry.store("Pos", BlockPos.CODEC, pos);
			ListTag list = new ListTag();
			list.add(entry);
			tag.put("KnotConnectionPositions", list);
		}

		return tag;
	}

	private interface Body {
		void run(Scene scene);
	}

	private static class Scene {
		private final GameTestHelper helper;
		private final ServerLevel level;
		private final ServerPlayer player;
		private final AABB area;
		private final List<String> failures = new ArrayList<>();

		Scene(GameTestHelper helper) {
			this.helper = helper;
			this.level = helper.getLevel();
			this.player = (ServerPlayer) helper.makeMockServerPlayer(GameType.SURVIVAL);
			this.area = helper.getBounds().inflate(4).expandTowards(0, 24, 0);
		}

		void run(Body body) {
			helper.setBlock(TARGET_FENCE, Blocks.OAK_FENCE);
			helper.setBlock(NEAR_FENCE, Blocks.OAK_FENCE);
			helper.setBlock(FAR_FENCE, Blocks.OAK_FENCE);
			Vec3 pos = helper.absoluteVec(new Vec3(3.5, 1, 3.5));
			player.setPos(pos.x, pos.y, pos.z);

			try {
				body.run(this);
			} finally {
				LongLeads.enabled = false;
				level.getEntitiesOfClass(Entity.class, area, e -> !(e instanceof Player) && !(e instanceof ItemEntity)).forEach(Entity::discard);
				level.getEntitiesOfClass(ItemEntity.class, area).forEach(Entity::discard);
				helper.setBlock(FAR_FENCE, Blocks.AIR);
			}

			if (failures.isEmpty()) {
				helper.succeed();
			} else {
				helper.fail("Expected that " + String.join(", and that ", failures));
			}
		}

		void check(boolean ok, String expected) {
			if (!ok) failures.add(expected);
		}

		LeashFenceKnotEntity createKnot(BlockPos fence) {
			return LeashFenceKnotEntity.getOrCreateKnot(level, helper.absolutePos(fence));
		}

		@Nullable LeashFenceKnotEntity knotAt(BlockPos fence) {
			return LeashFenceKnotEntity.getKnot(level, helper.absolutePos(fence)).orElse(null);
		}

		/** The far fence's knot, led by the player. */
		LeashFenceKnotEntity ledFarKnot() {
			return ledKnot(FAR_FENCE, player);
		}

		/** The knot of a fence, led by a player. */
		LeashFenceKnotEntity ledKnot(BlockPos fence, ServerPlayer holder) {
			LeashFenceKnotEntity knot = createKnot(fence);
			((Leashable) knot).setLeashedTo(holder, true);
			return knot;
		}

		/** Gives the knot the connections of a save. */
		void load(LeashFenceKnotEntity knot, CompoundTag saved) {
			KnotConnectionManager.getManager(knot).readFromView(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), saved));
		}

		/** Puts the knot in the state it has after the world was saved and loaded again. */
		void saveAndLoad(LeashFenceKnotEntity knot) {
			TagValueOutput output = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, level.registryAccess());
			knot.saveWithoutId(output);
			knot.load(TagValueInput.create(ProblemReporter.DISCARDING, level.registryAccess(), output.buildResult()));
		}

		boolean connected(LeashFenceKnotEntity a, LeashFenceKnotEntity b) {
			return KnotConnectionManager.getManager(a).getConnectedUuids().contains(b.getUUID())
				&& KnotConnectionManager.getManager(b).getConnectedUuids().contains(a.getUUID());
		}

		void discardItems() {
			level.getEntitiesOfClass(ItemEntity.class, area).forEach(Entity::discard);
		}

		int droppedLeads() {
			return level.getEntitiesOfClass(ItemEntity.class, area, e -> e.getItem().is(Items.LEAD))
				.stream().mapToInt(e -> e.getItem().getCount()).sum();
		}
	}
}
