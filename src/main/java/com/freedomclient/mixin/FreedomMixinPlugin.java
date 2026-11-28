package com.freedomclient.mixin;

import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

/**
 * Mixins que dependen de la versión de Minecraft: los de {@link #EXTRA} solo existen en esta versión (están en
 * versions/&lt;versión&gt;/src/main/java) y los de {@link #SKIP} no se aplican porque su método ya no existe. La lista
 * normal de freedomclient.mixins.json es la de 1.21.11.
 */
public class FreedomMixinPlugin implements IMixinConfigPlugin {
	//#if MC >= 26.2
	//$$ private static final List<String> EXTRA = List.of("GuiSetScreenMixin", "LevelClockMixin");
	//$$ private static final Set<String> SKIP = Set.of("ClientLevelDataMixin");
	//#else
	private static final List<String> EXTRA = List.of();
	private static final Set<String> SKIP = Set.of();
	//#endif

	@Override
	public void onLoad(String mixinPackage) {
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		return !SKIP.contains(mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1));
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return EXTRA.isEmpty() ? null : EXTRA;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
