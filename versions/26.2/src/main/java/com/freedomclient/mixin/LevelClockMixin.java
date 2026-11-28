package com.freedomclient.mixin;

import com.freedomclient.module.visual.VisualsModule;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Optional;

/**
 * Solo en 26.2 (ver FreedomMixinPlugin): la hora del día sale de los relojes del mundo (getClockTimeTicks) en vez de
 * ClientLevelData.getDayTime. Visuals cambia la que ves en el cliente, como ClientLevelDataMixin en 1.21.11.
 */
@Mixin(Level.class)
public class LevelClockMixin {
	@Inject(method = "getClockTimeTicks", at = @At("RETURN"), cancellable = true)
	private void freedomclient$dayTime(Optional<?> clock, CallbackInfoReturnable<Long> cir) {
		if (!((Object) this instanceof ClientLevel)) return;
		long time = VisualsModule.dayTime(cir.getReturnValueJ());
		if (time != cir.getReturnValueJ()) cir.setReturnValue(time);
	}
}
