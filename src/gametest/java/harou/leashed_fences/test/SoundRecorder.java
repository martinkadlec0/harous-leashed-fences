package harou.leashed_fences.test;

import net.minecraft.core.Holder;
import net.minecraft.sounds.SoundEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * The sounds the server has played, in order, by name ("minecraft:item.lead.tied").
 * A server only sends sounds to its players, so the tests listen in through {@link harou.leashed_fences.test.mixin.ServerLevelMixin}.
 */
public class SoundRecorder {
	private static final List<String> PLAYED = new ArrayList<>();

	public static void record(Holder<SoundEvent> sound) {
		PLAYED.add(sound.getRegisteredName());
	}

	public static void clear() {
		PLAYED.clear();
	}

	public static List<String> played() {
		return List.copyOf(PLAYED);
	}
}
