package harou.leashed_fences;

import harou.leashed_fences.network.EntityTrackingHandler;
import harou.leashed_fences.network.KnotConnectionSyncS2CPacket;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.EntityTrackingEvents;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LeashedFencesMod implements ModInitializer {
	public static final String MOD_ID = "leashed-fences";
	public static final boolean SHOW_DEBUG_NAMES = false;

	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// Register custom packet for syncing knot connections
		PayloadTypeRegistry.clientboundPlay().register(KnotConnectionSyncS2CPacket.ID, KnotConnectionSyncS2CPacket.CODEC);

		// Register entity tracking event handler
		EntityTrackingEvents.START_TRACKING.register(EntityTrackingHandler::onStartTracking);

		LOGGER.info("Leashed Fences mod initialized! Fences can now be leashed together!");
	}
}