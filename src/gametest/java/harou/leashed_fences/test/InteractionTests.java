package harou.leashed_fences.test;

import harou.leashed_fences.util.KnotConnectionManager;

import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Right-clicks on a fence and on its knot, for the cases of docs/modded-behaviour.md.
 *
 * Every case builds a small scene, does one right-click through {@link ClickDriver} and compares the scene
 * afterwards with what the expected {@link Action} would have made of it. A case runs within one tick, so each
 * test method goes through its whole list at once and reports all cases that failed.
 *
 * The scene:
 * - the target fence, which is the one clicked, with or without a knot
 * - the player, with something in the hands, leading a mob and/or the knot of the "led" fence and/or the target's knot
 * - the target's knot, holding a mob and/or connected to the knot of the "far" fence and/or led by another player
 * - the far fence's knot, which another player can lead as well
 */
public class InteractionTests {
	private static final Logger LOGGER = LoggerFactory.getLogger("leashed-fences-test");

	private static final BlockPos TARGET_FENCE = new BlockPos(1, 1, 1);
	private static final BlockPos LED_FENCE = new BlockPos(5, 1, 1);
	private static final BlockPos FAR_FENCE = new BlockPos(1, 1, 5);

	/** What a hand holds. */
	private enum Hand { NONE, LEAD, STICK, SHEARS }

	/** What the player leads: a mob, the knot of the led fence, the knot of the target fence. */
	private enum Led { MOB, KNOT, THIS }

	/**
	 * What the target fence's knot has: a mob, a connection to the far fence, a lead to another player.
	 * FAR_LED goes with FENCE: another player leads the far fence's knot.
	 * LED_FENCE is a connection to the led fence: a second fence connection, or with Led.KNOT a fence the player
	 * is about to connect a second time.
	 */
	private enum Has { MOB, FENCE, OTHER_PLAYER, FAR_LED, LED_FENCE }

	private static final String TIED = "minecraft:item.lead.tied";
	private static final String UNTIED = "minecraft:item.lead.untied";
	private static final String SNIP = "minecraft:item.shears.snip";

	/** What a click is expected to do. */
	private enum Action {
		/** Nothing changes. */
		NOTHING,
		/** Everything the player leads is tied to the target fence: mobs to its knot, led knots become connections. */
		TIE_ALL,
		/** The target's knot is connected to the player, using up one lead. */
		CONNECT_PLAYER,
		/** The lead between the target's knot and the player is removed and dropped. */
		DROP_PLAYER_LEAD,
		/** The player takes over the mobs of the target's knot. */
		PICK_UP_MOBS,
		/** The player takes over the fence connections of the target's knot (leads the knots at their other ends). */
		PICK_UP_FENCES,
		/** The fence connections of the target's knot are removed and their leads dropped. */
		DISCARD_FENCES,
		/** Shears: every lead on the target's knot is removed and dropped. */
		CUT_ALL
	}

	@GameTest
	public void emptyHands(GameTestHelper helper) {
		Run run = new Run(helper, Hand.NONE, Hand.NONE);

		run.leads().knot().expect(Action.NOTHING, Action.NOTHING, null, null);
		run.leads().knot(Has.MOB).expect(Action.NOTHING, Action.NOTHING, Action.PICK_UP_MOBS, Action.NOTHING);
		run.leads().knot(Has.MOB, Has.FENCE).expect(Action.NOTHING, Action.NOTHING, Action.PICK_UP_MOBS, Action.DISCARD_FENCES);
		run.leads().knot(Has.FENCE).expect(Action.NOTHING, Action.NOTHING, Action.PICK_UP_FENCES, Action.DISCARD_FENCES);

		run.leads(Led.MOB).knot().expect(Action.TIE_ALL, Action.TIE_ALL, null, null);
		run.leads(Led.KNOT).knot().expect(Action.TIE_ALL, Action.TIE_ALL, null, null);
		run.leads(Led.MOB, Led.KNOT).knot().expect(Action.TIE_ALL, Action.TIE_ALL, null, null);

		run.leads(Led.THIS).knot().expectAll(Action.DROP_PLAYER_LEAD);
		run.leads(Led.THIS).knot(Has.MOB).expectAll(Action.DROP_PLAYER_LEAD);
		run.leads(Led.THIS).knot(Has.FENCE).expectAll(Action.DROP_PLAYER_LEAD);
		run.leads(Led.THIS, Led.MOB).knot().expectAll(Action.DROP_PLAYER_LEAD);

		run.leads(Led.MOB).knot(Has.MOB).expectAll(Action.TIE_ALL);
		run.leads(Led.KNOT).knot(Has.MOB).expectAll(Action.TIE_ALL);
		run.leads(Led.MOB).knot(Has.FENCE).expectAll(Action.TIE_ALL);
		run.leads(Led.KNOT).knot(Has.FENCE).expectAll(Action.TIE_ALL);
		run.leads(Led.MOB, Led.KNOT).knot(Has.MOB, Has.FENCE).expectAll(Action.TIE_ALL);

		// Two fence connections: both are picked up, or both dropped
		run.leads().knot(Has.FENCE, Has.LED_FENCE).expect(Action.NOTHING, Action.NOTHING, Action.PICK_UP_FENCES, Action.DISCARD_FENCES);

		// Two fences are only connected once: the lead of a second connection is dropped
		run.leads(Led.KNOT).knot(Has.LED_FENCE).expectAll(Action.TIE_ALL);
		run.leads(Led.KNOT, Led.MOB).knot(Has.LED_FENCE).expectAll(Action.TIE_ALL);

		run.finish();
	}

	@GameTest
	public void leadInMainHand(GameTestHelper helper) {
		leadInHand(new Run(helper, Hand.LEAD, Hand.NONE));
	}

	@GameTest
	public void leadInOffHand(GameTestHelper helper) {
		leadInHand(new Run(helper, Hand.NONE, Hand.LEAD));
	}

	@GameTest
	public void leadInOffHandOtherItemInMainHand(GameTestHelper helper) {
		leadInHand(new Run(helper, Hand.STICK, Hand.LEAD));
	}

	@GameTest
	public void leadInBothHands(GameTestHelper helper) {
		leadInHand(new Run(helper, Hand.LEAD, Hand.LEAD));
	}

	private static void leadInHand(Run run) {
		run.leads().knot().expect(Action.CONNECT_PLAYER, Action.CONNECT_PLAYER, null, null);
		run.leads().knot(Has.MOB).expect(Action.CONNECT_PLAYER, Action.CONNECT_PLAYER, Action.PICK_UP_MOBS, Action.CONNECT_PLAYER);
		run.leads().knot(Has.MOB, Has.FENCE).expect(Action.CONNECT_PLAYER, Action.CONNECT_PLAYER, Action.PICK_UP_MOBS, Action.CONNECT_PLAYER);
		run.leads().knot(Has.FENCE).expectAll(Action.CONNECT_PLAYER);

		// The modifier click on a fence starts another lead instead of tying the ones the player leads
		run.leads(Led.MOB).knot().expect(Action.TIE_ALL, Action.CONNECT_PLAYER, null, null);
		run.leads(Led.KNOT).knot().expect(Action.TIE_ALL, Action.CONNECT_PLAYER, null, null);

		run.leads(Led.THIS).knot().expectAll(Action.DROP_PLAYER_LEAD);
		run.leads(Led.THIS, Led.MOB).knot(Has.MOB).expectAll(Action.DROP_PLAYER_LEAD);

		run.leads(Led.MOB).knot(Has.MOB).expect(Action.TIE_ALL, Action.CONNECT_PLAYER, Action.TIE_ALL, Action.TIE_ALL);
		run.leads(Led.KNOT).knot(Has.FENCE).expect(Action.TIE_ALL, Action.CONNECT_PLAYER, Action.TIE_ALL, Action.TIE_ALL);
		run.leads(Led.MOB, Led.KNOT).knot(Has.MOB, Has.FENCE).expect(Action.TIE_ALL, Action.CONNECT_PLAYER, Action.TIE_ALL, Action.TIE_ALL);

		run.finish();
	}

	@GameTest
	public void otherItemInMainHand(GameTestHelper helper) {
		otherItem(new Run(helper, Hand.STICK, Hand.NONE));
	}

	@GameTest
	public void otherItemInOffHand(GameTestHelper helper) {
		otherItem(new Run(helper, Hand.NONE, Hand.STICK));
	}

	/** Same as empty hands, except that sneaking with an item skips the fence's own interaction. */
	private static void otherItem(Run run) {
		run.leads().knot().expect(Action.NOTHING, Action.NOTHING, null, null);
		run.leads().knot(Has.MOB, Has.FENCE).expect(Action.NOTHING, Action.NOTHING, Action.PICK_UP_MOBS, Action.DISCARD_FENCES);
		run.leads().knot(Has.FENCE).expect(Action.NOTHING, Action.NOTHING, Action.PICK_UP_FENCES, Action.DISCARD_FENCES);

		run.leads(Led.MOB).knot().expect(Action.TIE_ALL, Action.NOTHING, null, null);
		run.leads(Led.KNOT).knot().expect(Action.TIE_ALL, Action.NOTHING, null, null);
		run.leads(Led.THIS).knot().expect(Action.DROP_PLAYER_LEAD, Action.NOTHING, Action.DROP_PLAYER_LEAD, Action.DROP_PLAYER_LEAD);
		run.leads(Led.MOB).knot(Has.MOB).expect(Action.TIE_ALL, Action.NOTHING, Action.TIE_ALL, Action.TIE_ALL);
		run.leads(Led.KNOT).knot(Has.FENCE).expect(Action.TIE_ALL, Action.NOTHING, Action.TIE_ALL, Action.TIE_ALL);

		run.finish();
	}

	@GameTest
	public void shears(GameTestHelper helper) {
		Run run = new Run(helper, Hand.SHEARS, Hand.NONE);

		run.leads().knot(Has.MOB).expect(Action.NOTHING, Action.NOTHING, Action.CUT_ALL, Action.CUT_ALL);
		run.leads().knot(Has.FENCE).expect(Action.NOTHING, Action.NOTHING, Action.CUT_ALL, Action.CUT_ALL);
		run.leads().knot(Has.MOB, Has.FENCE).expect(Action.NOTHING, Action.NOTHING, Action.CUT_ALL, Action.CUT_ALL);
		run.leads().knot(Has.MOB, Has.FENCE, Has.LED_FENCE).expect(Action.NOTHING, Action.NOTHING, Action.CUT_ALL, Action.CUT_ALL);

		run.finish();
	}

	/** A knot is always clicked with the main hand, so shears in the off-hand are just another item. */
	@GameTest
	public void shearsInOffHand(GameTestHelper helper) {
		Run run = new Run(helper, Hand.NONE, Hand.SHEARS);

		run.leads().knot(Has.MOB).expect(Action.NOTHING, Action.NOTHING, Action.PICK_UP_MOBS, Action.NOTHING);

		run.finish();
	}

	@GameTest
	public void knotLedByAnotherPlayer(GameTestHelper helper) {
		Run run = new Run(helper, Hand.NONE, Hand.NONE);

		run.leads().knot(Has.OTHER_PLAYER).expectAll(Action.NOTHING);
		run.leads().knot(Has.OTHER_PLAYER, Has.MOB).expect(Action.NOTHING, Action.NOTHING, Action.PICK_UP_MOBS, Action.NOTHING);
		run.leads(Led.MOB).knot(Has.OTHER_PLAYER).expectAll(Action.TIE_ALL);
		run.leads(Led.KNOT).knot(Has.OTHER_PLAYER).expectAll(Action.TIE_ALL);

		// A fence lead can't be picked up when a player already leads the knot at its other end
		run.leads().knot(Has.FENCE, Has.FAR_LED).expect(Action.NOTHING, Action.NOTHING, Action.NOTHING, Action.DISCARD_FENCES);

		run.finish();
	}

	/** A knot that another player leads can't be connected to this player, the same as Vanilla does for mobs. */
	@GameTest
	public void knotLedByAnotherPlayerLeadInHand(GameTestHelper helper) {
		Run run = new Run(helper, Hand.LEAD, Hand.NONE);

		run.leads().knot(Has.OTHER_PLAYER).expectAll(Action.NOTHING);
		run.leads().knot(Has.OTHER_PLAYER, Has.MOB).expect(Action.NOTHING, Action.NOTHING, Action.PICK_UP_MOBS, Action.NOTHING);
		run.leads().knot(Has.OTHER_PLAYER, Has.FENCE).expectAll(Action.NOTHING);
		run.leads(Led.MOB).knot(Has.OTHER_PLAYER).expect(Action.TIE_ALL, Action.NOTHING, Action.TIE_ALL, Action.TIE_ALL);
		run.leads(Led.KNOT).knot(Has.OTHER_PLAYER).expect(Action.TIE_ALL, Action.NOTHING, Action.TIE_ALL, Action.TIE_ALL);

		run.finish();
	}

	/**
	 * A knot at the other end of a fence connection disappears without saying so (punched, fence broken): the knot
	 * that is left notices on its next tick, drops the lead, and goes too unless it still has something else.
	 *
	 * It only does so once the entities around it are loaded (a knot that is not loaded yet is not gone), and
	 * next to a freshly placed test that takes a few ticks. So this test waits first.
	 */
	@GameTest(maxTicks = 200)
	public void connectionToRemovedKnot(GameTestHelper helper) {
		helper.runAfterDelay(100, () -> checkConnectionToRemovedKnot(helper));
	}

	private static void checkConnectionToRemovedKnot(GameTestHelper helper) {
		ServerLevel level = helper.getLevel();
		AABB area = helper.getBounds().inflate(4);
		List<String> failures = new ArrayList<>();

		for (boolean withMob : List.of(false, true)) {
			helper.setBlock(TARGET_FENCE, Blocks.OAK_FENCE);
			helper.setBlock(FAR_FENCE, Blocks.OAK_FENCE);
			LeashFenceKnotEntity knot = LeashFenceKnotEntity.getOrCreateKnot(level, helper.absolutePos(TARGET_FENCE));
			LeashFenceKnotEntity farKnot = LeashFenceKnotEntity.getOrCreateKnot(level, helper.absolutePos(FAR_FENCE));
			KnotConnectionManager.createConnection(knot, farKnot);
			if (withMob) {
				helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(2.5, 1, 3.5)).setLeashedTo(knot, true);
			}

			farKnot.discard();
			knot.tick();

			String name = withMob ? "knot with a mob" : "knot with nothing else";
			int drops = level.getEntitiesOfClass(ItemEntity.class, area, e -> e.getItem().is(Items.LEAD))
				.stream().mapToInt(e -> e.getItem().getCount()).sum();
			if (drops != 1) failures.add(name + ": leads dropped should be 1 but is " + drops);
			if (KnotConnectionManager.getManager(knot).hasConnections()) failures.add(name + ": the connection is still there");
			if (knot.isRemoved() == withMob) failures.add(name + ": knot removed should be " + !withMob + " but is " + knot.isRemoved());

			level.getEntitiesOfClass(Entity.class, area, e -> !(e instanceof Player) && !(e instanceof ItemEntity)).forEach(Entity::discard);
			level.getEntitiesOfClass(ItemEntity.class, area).forEach(Entity::discard);
		}

		if (failures.isEmpty()) {
			helper.succeed();
		} else {
			helper.fail(String.join("\n", failures));
		}
	}

	/**
	 * The cases of one test method: the same hands for all of them.
	 */
	private static class Run {
		private final GameTestHelper helper;
		private final ServerLevel level;
		private final Hand main;
		private final Hand off;
		private final ServerPlayer player;
		private final ServerPlayer otherPlayer;
		private final List<String> failures = new ArrayList<>();
		private int cases;

		private Set<Led> led = EnumSet.noneOf(Led.class);
		private Set<Has> has = EnumSet.noneOf(Has.class);

		private @Nullable Mob ledMob;
		private @Nullable Mob knotMob;

		Run(GameTestHelper helper, Hand main, Hand off) {
			this.helper = helper;
			this.level = helper.getLevel();
			this.main = main;
			this.off = off;
			this.player = (ServerPlayer) helper.makeMockServerPlayer(GameType.SURVIVAL);
			this.otherPlayer = (ServerPlayer) helper.makeMockServerPlayer(GameType.SURVIVAL);
		}

		/** What the player leads in the next cases. */
		Run leads(Led... led) {
			this.led = led.length == 0 ? EnumSet.noneOf(Led.class) : EnumSet.copyOf(List.of(led));
			return this;
		}

		/** What the target fence's knot has in the next cases. Nothing, and not led by the player: no knot. */
		Run knot(Has... has) {
			this.has = has.length == 0 ? EnumSet.noneOf(Has.class) : EnumSet.copyOf(List.of(has));
			return this;
		}

		void expectAll(Action action) {
			expect(action, action, action, action);
		}

		/** The expected result of each of the four clicks. The knot ones are null when there is no knot to click. */
		void expect(Action fence, Action sneakFence, @Nullable Action knot, @Nullable Action sneakKnot) {
			runCase(false, false, fence);
			runCase(false, true, sneakFence);
			if (knot != null) runCase(true, false, knot);
			if (sneakKnot != null) runCase(true, true, sneakKnot);
		}

		void finish() {
			clear();

			if (failures.isEmpty()) {
				LOGGER.info("{} cases passed (main hand {}, off-hand {})", cases, main, off);
				helper.succeed();
				return;
			}

			String message = failures.size() + " of " + cases + " cases failed (main hand " + main + ", off-hand " + off + "):\n"
				+ String.join("\n", failures);
			LOGGER.error(message);
			helper.fail(message);
		}

		private void runCase(boolean onKnot, boolean sneak, Action expected) {
			cases++;
			String name = (sneak ? "modifier " : "") + "click on " + (onKnot ? "knot" : "fence")
				+ ", player leads " + led + ", knot has " + has;

			try {
				clear();
				build();

				SoundRecorder.clear();
				Map<String, Object> before = scene();
				Map<String, Object> wanted = apply(expected, before);

				player.setShiftKeyDown(sneak);
				if (onKnot) {
					ClickDriver.rightClickKnot(player, knotAt(TARGET_FENCE));
				} else {
					ClickDriver.rightClickFence(player, helper.absolutePos(TARGET_FENCE));
				}

				Map<String, Object> after = scene();
				List<String> differences = new ArrayList<>();
				for (String key : wanted.keySet()) {
					if (!wanted.get(key).equals(after.get(key))) {
						differences.add(key + " should be " + wanted.get(key) + " but is " + after.get(key));
					}
				}

				if (!differences.isEmpty()) {
					failures.add("- " + name + ": expected " + expected + ", but " + String.join(", ", differences));
				}
			} catch (RuntimeException e) {
				LOGGER.error("Case threw: {}", name, e);
				failures.add("- " + name + ": expected " + expected + ", but it threw " + e);
			}
		}

		private void build() {
			helper.setBlock(TARGET_FENCE, Blocks.OAK_FENCE);
			helper.setBlock(LED_FENCE, Blocks.OAK_FENCE);
			helper.setBlock(FAR_FENCE, Blocks.OAK_FENCE);

			place(player, 3.5, 3.5);
			place(otherPlayer, 4.5, 4.5);
			player.setItemInHand(InteractionHand.MAIN_HAND, stack(main));
			player.setItemInHand(InteractionHand.OFF_HAND, stack(off));

			ledMob = null;
			knotMob = null;

			if (has.contains(Has.MOB)) {
				knotMob = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(2.5, 1, 3.5));
				knotMob.setLeashedTo(createKnot(TARGET_FENCE), true);
			}
			if (has.contains(Has.FENCE)) {
				KnotConnectionManager.createConnection(createKnot(TARGET_FENCE), createKnot(FAR_FENCE));
			}
			if (has.contains(Has.LED_FENCE)) {
				KnotConnectionManager.createConnection(createKnot(TARGET_FENCE), createKnot(LED_FENCE));
			}
			if (has.contains(Has.FAR_LED)) {
				leashable(createKnot(FAR_FENCE)).setLeashedTo(otherPlayer, true);
			}
			if (has.contains(Has.OTHER_PLAYER)) {
				leashable(createKnot(TARGET_FENCE)).setLeashedTo(otherPlayer, true);
			}

			if (led.contains(Led.MOB)) {
				ledMob = helper.spawnWithNoFreeWill(EntityTypes.COW, new Vec3(3.5, 1, 2.5));
				ledMob.setLeashedTo(player, true);
			}
			if (led.contains(Led.KNOT)) {
				leashable(createKnot(LED_FENCE)).setLeashedTo(player, true);
			}
			if (led.contains(Led.THIS)) {
				leashable(createKnot(TARGET_FENCE)).setLeashedTo(player, true);
			}
		}

		/** Removes what the last case left behind. Dropped items last, in case removing something drops one. */
		private void clear() {
			AABB area = helper.getBounds().inflate(4);
			level.getEntitiesOfClass(Entity.class, area, e -> !(e instanceof Player) && !(e instanceof ItemEntity)).forEach(Entity::discard);
			level.getEntitiesOfClass(ItemEntity.class, area).forEach(Entity::discard);
			player.getInventory().clearContent();
			player.setShiftKeyDown(false);
		}

		/** Everything a click can change, by name. */
		private Map<String, Object> scene() {
			LeashFenceKnotEntity target = knotAt(TARGET_FENCE);
			LeashFenceKnotEntity ledKnot = knotAt(LED_FENCE);
			LeashFenceKnotEntity farKnot = knotAt(FAR_FENCE);

			Map<String, Object> scene = new LinkedHashMap<>();
			scene.put("holder of the player's mob", holder(ledMob));
			scene.put("holder of the knot's mob", holder(knotMob));
			scene.put("target knot exists", target != null);
			scene.put("holder of the target knot", target == null ? "-" : holder(target));
			scene.put("led fence's knot exists", ledKnot != null);
			scene.put("holder of the led fence's knot", ledKnot == null ? "-" : holder(ledKnot));
			scene.put("far fence's knot exists", farKnot != null);
			scene.put("holder of the far fence's knot", farKnot == null ? "-" : holder(farKnot));
			scene.put("target connected to led fence", connected(target, ledKnot));
			scene.put("target connected to far fence", connected(target, farKnot));
			scene.put("leads in main hand", leads(InteractionHand.MAIN_HAND));
			scene.put("leads in off-hand", leads(InteractionHand.OFF_HAND));
			scene.put("leads dropped", level.getEntitiesOfClass(ItemEntity.class, helper.getBounds().inflate(4), e -> e.getItem().is(Items.LEAD))
				.stream().mapToInt(e -> e.getItem().getCount()).sum());
			scene.put("sounds played", SoundRecorder.played());
			return scene;
		}

		/** What the scene should look like after the action. */
		private Map<String, Object> apply(Action action, Map<String, Object> before) {
			Map<String, Object> scene = new LinkedHashMap<>(before);
			int drops = (int) scene.get("leads dropped");
			List<String> sounds = List.of();

			switch (action) {
				case NOTHING -> {
				}
				case TIE_ALL -> {
					// One tie sound for the click, whatever the number of leads, and only if something was tied
					if (scene.get("holder of the player's mob").equals("player")) {
						scene.put("holder of the player's mob", "target knot");
						sounds = List.of(TIED);
					}
					if (scene.get("holder of the led fence's knot").equals("player")) {
						scene.put("holder of the led fence's knot", "nobody");
						if (scene.get("target connected to led fence").equals("yes")) {
							drops++;
						} else {
							scene.put("target connected to led fence", "yes");
							sounds = List.of(TIED);
						}
					}
					scene.put("target knot exists", true);
					if (scene.get("holder of the target knot").equals("-")) {
						scene.put("holder of the target knot", "nobody");
					}
				}
				case CONNECT_PLAYER -> {
					scene.put("target knot exists", true);
					scene.put("holder of the target knot", "player");
					sounds = List.of(TIED);
					String hand = (int) scene.get("leads in main hand") > 0 ? "leads in main hand" : "leads in off-hand";
					scene.put(hand, (int) scene.get(hand) - 1);
				}
				case DROP_PLAYER_LEAD -> {
					scene.put("holder of the target knot", "nobody");
					sounds = List.of(UNTIED);
					drops++;
				}
				case PICK_UP_MOBS -> {
					scene.put("holder of the knot's mob", "player");
					sounds = List.of(UNTIED);
				}
				case PICK_UP_FENCES -> {
					sounds = List.of(UNTIED);
					for (String fence : List.of("led", "far")) {
						if (scene.get("target connected to " + fence + " fence").equals("yes")) {
							scene.put("target connected to " + fence + " fence", "no");
							scene.put("holder of the " + fence + " fence's knot", "player");
						}
					}
				}
				case DISCARD_FENCES, CUT_ALL -> {
					sounds = List.of(action == Action.CUT_ALL ? SNIP : UNTIED);
					for (String fence : List.of("led", "far")) {
						if (scene.get("target connected to " + fence + " fence").equals("yes")) {
							scene.put("target connected to " + fence + " fence", "no");
							drops++;
						}
					}
					if (action == Action.CUT_ALL) {
						if (scene.get("holder of the knot's mob").equals("target knot")) {
							scene.put("holder of the knot's mob", "nobody");
							drops++;
						}
						if (!scene.get("holder of the target knot").equals("nobody")) {
							scene.put("holder of the target knot", "nobody");
							drops++;
						}
					}
				}
			}

			scene.put("leads dropped", drops);
			scene.put("sounds played", sounds);

			// A knot only stays while it has a mob, a holder or a connection
			for (String fence : List.of("led", "far")) {
				boolean needed = !List.of("nobody", "-").contains(scene.get("holder of the " + fence + " fence's knot"))
					|| scene.get("target connected to " + fence + " fence").equals("yes");
				if (!needed) {
					scene.put(fence + " fence's knot exists", false);
					scene.put("holder of the " + fence + " fence's knot", "-");
				}
			}

			boolean targetNeeded = scene.get("holder of the player's mob").equals("target knot")
				|| scene.get("holder of the knot's mob").equals("target knot")
				|| !List.of("nobody", "-").contains(scene.get("holder of the target knot"))
				|| scene.get("target connected to led fence").equals("yes")
				|| scene.get("target connected to far fence").equals("yes");
			if (!targetNeeded) {
				scene.put("target knot exists", false);
				scene.put("holder of the target knot", "-");
			}

			return scene;
		}

		private void place(ServerPlayer who, double x, double z) {
			Vec3 pos = helper.absoluteVec(new Vec3(x, 1, z));
			who.setPos(pos.x, pos.y, pos.z);
		}

		private static ItemStack stack(Hand hand) {
			return switch (hand) {
				case NONE -> ItemStack.EMPTY;
				case LEAD -> new ItemStack(Items.LEAD, 2);
				case STICK -> new ItemStack(Items.STICK);
				case SHEARS -> new ItemStack(Items.SHEARS);
			};
		}

		private int leads(InteractionHand hand) {
			ItemStack stack = player.getItemInHand(hand);
			return stack.is(Items.LEAD) ? stack.getCount() : 0;
		}

		private LeashFenceKnotEntity createKnot(BlockPos fence) {
			return LeashFenceKnotEntity.getOrCreateKnot(level, helper.absolutePos(fence));
		}

		private @Nullable LeashFenceKnotEntity knotAt(BlockPos fence) {
			return LeashFenceKnotEntity.getKnot(level, helper.absolutePos(fence)).orElse(null);
		}

		/** A knot is only Leashable through the mod's mixin, so the compiler does not know. */
		private static Leashable leashable(LeashFenceKnotEntity knot) {
			return (Leashable) knot;
		}

		/** Who holds the lead of this mob or knot. "-" when the case has no such mob. */
		private String holder(@Nullable Entity entity) {
			if (entity == null) return "-";
			if (entity.isRemoved()) return "removed";

			Entity holder = ((Leashable) entity).getLeashHolder();
			if (holder == null) return "nobody";
			if (holder == player) return "player";
			if (holder == otherPlayer) return "other player";
			if (holder == knotAt(TARGET_FENCE)) return "target knot";
			return holder.toString();
		}

		/** "half" when only one of the two knots knows about the connection. */
		private static String connected(@Nullable LeashFenceKnotEntity a, @Nullable LeashFenceKnotEntity b) {
			if (a == null || b == null) return "no";

			boolean aToB = KnotConnectionManager.getManager(a).getConnectedUuids().contains(b.getUUID());
			boolean bToA = KnotConnectionManager.getManager(b).getConnectedUuids().contains(a.getUUID());
			return aToB && bToA ? "yes" : aToB || bToA ? "half" : "no";
		}
	}
}
