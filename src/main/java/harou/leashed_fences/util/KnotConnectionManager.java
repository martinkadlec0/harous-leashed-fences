package harou.leashed_fences.util;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import harou.leashed_fences.network.KnotConnectionSyncS2CPacket;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Leashable;
import net.minecraft.world.entity.decoration.LeashFenceKnotEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jetbrains.annotations.Nullable;

/**
 * Manages bidirectional connections between LeashKnotEntities.
 * This is a custom system separate from vanilla Leashable to support many-to-many connections.
 * 
 * It handles connection (Lead between knots) lifecycle, but NOT the lifecycle of the knot itself
 */
public class KnotConnectionManager {
	private static final String CONNECTIONS_NBT_KEY = "KnotConnections";
	private static final String POSITIONS_NBT_KEY = "KnotConnectionPositions";

	/**
	 * How far away a connected knot can be when its position is not known: the vanilla lead length, which is
	 * what limited a connection when those were saved.
	 */
	private static final int UNKNOWN_POSITION_RANGE = 12;

	private record ConnectionPosition(UUID uuid, BlockPos pos) {
		static final Codec<List<ConnectionPosition>> LIST_CODEC = RecordCodecBuilder.<ConnectionPosition>create(instance -> instance.group(
			UUIDUtil.CODEC.fieldOf("UUID").forGetter(ConnectionPosition::uuid),
			BlockPos.CODEC.fieldOf("Pos").forGetter(ConnectionPosition::pos)
		).apply(instance, ConnectionPosition::new)).listOf();
	}

	/**
	 * The knots this one is connected to: their UUID, and the fence they are on.
	 * This is stored on each LeashKnotEntity via mixin.
	 *
	 * A knot never moves, so the fence tells where to look for a knot that can't be found, however long the lead
	 * is: it is only gone for good if that place is loaded. The fence is null when it is not known: on the
	 * client, which only gets the UUIDs, and for connections saved before the mod stored it (filled in the first
	 * time the other knot is seen).
	 */
	private final Map<UUID, @Nullable BlockPos> connections = new HashMap<>();

	public void checkDistance(LeashFenceKnotEntity self) {
		var knots = this.getConnectedKnots(self);
		if (!(self instanceof Leashable leashableSelf)) return;

		for (var knot : knots) {
			if (!(knot instanceof Leashable leashableKnot)) continue;
			double d = leashableSelf.leashDistanceTo(knot);
			if (d > leashableKnot.leashSnapDistance()) {
				removeConnection(self, knot, true);
			}
		}
	}

	/**
	 * Removes the connections to knots that no longer exist, and drops their leads.
	 *
	 * Vanilla would also check snapping distance here, but since Knots can't move we can
	 * optimize and just check only when new connection is created.
	 * {@link KnotInteractionActions#passLeadsFromPlayerToKnot}
	 */
	public static <E extends LeashFenceKnotEntity & Leashable> void tickLeash(ServerLevel serverLevel, E knot) {
		KnotConnectionManager manager = getManager(knot);

		for (UUID uuid : List.copyOf(manager.connections.keySet())) {
			if (serverLevel.getEntity(uuid) instanceof LeashFenceKnotEntity connectedKnot) {
				manager.connections.put(uuid, connectedKnot.getPos());

				// Left over from a connection the other knot has already removed (and dropped the lead of)
				if (!getManager(connectedKnot).connections.containsKey(knot.getUUID())) {
					removeConnection(knot, uuid, false);
				}
			} else if (manager.isGone(serverLevel, knot, uuid)) {
				removeConnection(knot, uuid, serverLevel.getGameRules().get(GameRules.ENTITY_DROPS));
			}
		}
	}

	/**
	 * Check if a connected knot that can't be found is gone for good, and not just not loaded.
	 *
	 * A knot is found as soon as its chunk ticks and the entities of that chunk are loaded. Entities are loaded
	 * separately from their chunk and a little later, so even a knot right next to this one can be missing for
	 * a few ticks after its chunk has loaded. A knot at the end of a long lead (a mod can remove the length
	 * limit) can be in a chunk that is not loaded at all.
	 */
	private boolean isGone(ServerLevel serverLevel, LeashFenceKnotEntity self, UUID uuid) {
		BlockPos pos = connections.get(uuid);
		if (pos != null) {
			return serverLevel.isPositionTickingWithEntitiesLoaded(ChunkPos.pack(pos));
		}

		BlockPos center = self.getPos();
		int minChunkX = SectionPos.blockToSectionCoord(center.getX() - UNKNOWN_POSITION_RANGE);
		int maxChunkX = SectionPos.blockToSectionCoord(center.getX() + UNKNOWN_POSITION_RANGE);
		int minChunkZ = SectionPos.blockToSectionCoord(center.getZ() - UNKNOWN_POSITION_RANGE);
		int maxChunkZ = SectionPos.blockToSectionCoord(center.getZ() + UNKNOWN_POSITION_RANGE);

		for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++) {
			for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++) {
				if (!serverLevel.isPositionTickingWithEntitiesLoaded(ChunkPos.pack(chunkX, chunkZ))) {
					return false;
				}
			}
		}

		return true;
	}

	/**
	 * Adds a bidirectional connection between two knots.
	 * Updates both knots' connection lists.
	 * @return true if connection was newly created (false if already existed)
	 */
	public static boolean createConnection(LeashFenceKnotEntity knotA, LeashFenceKnotEntity knotB) {
		if (knotA == knotB) {
			return false;
		}
		
		KnotConnectionManager managerA = getManager(knotA);
		KnotConnectionManager managerB = getManager(knotB);
		
		boolean addedA = !managerA.connections.containsKey(knotB.getUUID());
		boolean addedB = !managerB.connections.containsKey(knotA.getUUID());
		managerA.connections.put(knotB.getUUID(), knotB.getPos());
		managerB.connections.put(knotA.getUUID(), knotA.getPos());

		if (addedA) {
			if (!knotA.isRemoved() && knotA.level() instanceof ServerLevel) KnotConnectionSyncS2CPacket.sendToTracking(knotA);
		}

		if (addedB) {
			if (!knotB.isRemoved() && knotB.level() instanceof ServerLevel) KnotConnectionSyncS2CPacket.sendToTracking(knotB);
		}
		
		return addedA || addedB;
	}
	
	/**
	 * Removes a bidirectional connection between two knots.
	 * Updates both knots' connection lists.
	 * @return true if connection was removed (false if didn't exist)
	 */
	public static boolean removeConnection(LeashFenceKnotEntity knotA, LeashFenceKnotEntity knotB, boolean dropLead) {
		if (knotA == knotB) {
			return false;
		}
		
		KnotConnectionManager managerA = getManager(knotA);
		KnotConnectionManager managerB = getManager(knotB);
		
		boolean removedA = managerA.removeEntry(knotB.getUUID());
		boolean removedB = managerB.removeEntry(knotA.getUUID());

		if (removedA) {
			if (knotA instanceof Leashable leashableA) leashableA.onLeashRemoved();
			knotA.notifyLeasheeRemoved((Leashable) knotB);
			if (!knotA.isRemoved() && knotA.level() instanceof ServerLevel) KnotConnectionSyncS2CPacket.sendToTracking(knotA);
		}

		if (removedB) {
			if (knotB instanceof Leashable leashableB) leashableB.onLeashRemoved();
			knotB.notifyLeasheeRemoved((Leashable) knotA);
			if (!knotB.isRemoved() && knotB.level() instanceof ServerLevel) KnotConnectionSyncS2CPacket.sendToTracking(knotB);
		}

		if (removedA && removedB && dropLead) {
			knotA.spawnAtLocation((ServerLevel) knotA.level(), Items.LEAD);
		}
		
		return removedA || removedB;
	}

	/**
	 * Removes this knot's side of a connection, when the other knot is not there to remove its own: it no
	 * longer exists (punched, fence broken, ...), or it has removed its side before. Called from the knot's
	 * tick, see {@link #tickLeash}.
	 * @return true if connection was removed (false if it didn't exist)
	 */
	public static boolean removeConnection(LeashFenceKnotEntity knot, UUID connectedKnotId, boolean dropLead) {
		KnotConnectionManager managerA = getManager(knot);
		
		boolean removed = managerA.removeEntry(connectedKnotId);

		if (removed) {
			// Removes the knot if this was the last thing it had
			if (knot instanceof Leashable leashable) leashable.onLeashRemoved();
			if (!knot.isRemoved() && knot.level() instanceof ServerLevel) KnotConnectionSyncS2CPacket.sendToTracking(knot);
		}

		if (removed && dropLead) {
			knot.spawnAtLocation((ServerLevel) knot.level(), Items.LEAD);
		}

		return removed;
	}

	/** The fence can be null, so the value Map.remove returns does not tell if there was an entry. */
	private boolean removeEntry(UUID uuid) {
		boolean had = connections.containsKey(uuid);
		connections.remove(uuid);
		return had;
	}

	/**
	 * Removes all connections to knots that are loaded. A connection to a knot that is not loaded stays as it
	 * is: there is no other side to remove it from.
	 * @return true if at least one connection was removed
	 */
	public boolean clearAllConnections(LeashFenceKnotEntity self, boolean dropLead) {
		var connectedKnots = getConnectedKnots(self);

		// Remove this knot from all connected knots' lists
		for (var connectedKnot : connectedKnots) {
			removeConnection(self, connectedKnot, dropLead);
		}
		
		return !connectedKnots.isEmpty();
	}

	/**
	 * Resolves UUIDs to actual entity instances in the world, on either side.
	 * Knots that are not loaded (or, on the client, not tracked) are left out.
	 * The client calls this for every connected knot on every frame, so it has to stay a plain lookup.
	 */
	public List<LeashFenceKnotEntity> getConnectedKnots(LeashFenceKnotEntity self) {
		List<LeashFenceKnotEntity> connectedKnots = new ArrayList<>();
		Level world = self.level();

		for (UUID uuid : connections.keySet()) {
			if (world.getEntity(uuid) instanceof LeashFenceKnotEntity knot) {
				connectedKnots.add(knot);
			}
		}

		return connectedKnots;
	}
	
	/**
	 * Gets all connected knot UUIDs (raw data for networking)
	 */
	public Set<UUID> getConnectedUuids() {
		return new HashSet<>(connections.keySet());
	}
	
	/**
	 * Sets connected UUIDs (used when receiving from network)
	 */
	public void setConnectedUuids(Set<UUID> uuids) {
		this.connections.clear();
		for (UUID uuid : uuids) {
			this.connections.put(uuid, null);
		}
	}
	
	/**
	 * Checks if this knot has any connections
	 */
	public boolean hasConnections() {
		return !connections.isEmpty();
	}
	
	/**
	 * Gets the number of connections
	 */
	public int getConnectionCount() {
		return connections.size();
	}
	
	/**
	 * Writes connections to WriteView using codec.
	 * The UUIDs stay in the list older versions of the mod read, the fences go next to it.
	 */
	public void writeToView(ValueOutput view) {
		if (connections.isEmpty()) {
			return;
		}

		view.store(CONNECTIONS_NBT_KEY, UUIDUtil.CODEC_SET, connections.keySet());

		List<ConnectionPosition> positions = new ArrayList<>();
		connections.forEach((uuid, pos) -> {
			if (pos != null) positions.add(new ConnectionPosition(uuid, pos));
		});
		view.store(POSITIONS_NBT_KEY, ConnectionPosition.LIST_CODEC, positions);
	}
	
	/**
	 * Reads connections from ReadView using codec
	 */
	public void readFromView(ValueInput view) {
		connections.clear();
		view.read(CONNECTIONS_NBT_KEY, UUIDUtil.CODEC_SET).ifPresent(uuids -> uuids.forEach(uuid -> connections.put(uuid, null)));
		view.read(POSITIONS_NBT_KEY, ConnectionPosition.LIST_CODEC).ifPresent(positions -> positions.forEach(position -> {
			if (connections.containsKey(position.uuid())) connections.put(position.uuid(), position.pos());
		}));
	}
	
	/**
	 * Helper to get the connection manager from a LeashKnotEntity
	 */
	public static KnotConnectionManager getManager(LeashFenceKnotEntity knot) {
		if (knot instanceof harou.leashed_fences.api.KnotConnectionAccess access) {
			return access.leashedFences$getConnectionManager();
		}
		throw new IllegalStateException("LeashKnotEntity does not implement KnotConnectionAccess!");
	}
}
