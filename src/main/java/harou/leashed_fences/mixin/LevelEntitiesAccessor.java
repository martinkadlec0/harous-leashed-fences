package harou.leashed_fences.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.entity.LevelEntityGetter;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Opens the list of all loaded entities of a level, on either side.
 * Vanilla only offers a search by area, which can't find a knot a player leads from any distance.
 */
@Mixin(Level.class)
public interface LevelEntitiesAccessor {
	@Invoker("getEntities")
	LevelEntityGetter<Entity> leashedFences$getEntities();
}
