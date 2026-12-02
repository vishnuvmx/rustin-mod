package com.sihipz.rustin.mixin;

import com.sihipz.rustin.startup.StartupProfiler;
import net.fabricmc.loader.api.FabricLoader;
import org.objectweb.asm.tree.ClassNode;
import org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin;
import org.spongepowered.asm.mixin.extensibility.IMixinInfo;

import java.util.List;
import java.util.Set;

public final class RustinMixinPlugin implements IMixinConfigPlugin {
	private boolean hasVulkanMod;
	private boolean hasSodium;
	private boolean hasIris;
	private boolean hasDfuOptimizer;

	@Override
	public void onLoad(String mixinPackage) {
		StartupProfiler.markMixinPluginLoaded();
		FabricLoader loader = FabricLoader.getInstance();
		this.hasVulkanMod = loader.isModLoaded("vulkanmod");
		this.hasSodium = loader.isModLoaded("sodium") || loader.isModLoaded("embeddium");
		this.hasIris = loader.isModLoaded("iris")
			|| loader.isModLoaded("oculus")
			|| loader.isModLoaded("vitrail");
		this.hasDfuOptimizer = loader.isModLoaded("lazydfu") || loader.isModLoaded("modernfix");
	}

	@Override
	public String getRefMapperConfig() {
		return null;
	}

	@Override
	public boolean shouldApplyMixin(String targetClassName, String mixinClassName) {
		String simple = mixinClassName.substring(mixinClassName.lastIndexOf('.') + 1);

		if (this.hasVulkanMod && !simple.equals("RenderSystemMixin")) {
			return false;
		}

		if (this.hasSodium) {
			switch (simple) {
				case "VisGraphMixin", "VisibilitySetAccessor", "OctreeMixin",
					"SectionOcclusionGraphMixin", "FrustumAccessor",
					"BlockModelLighterCacheMixin", "ModelBlockRendererMixin" -> {
					return false;
				}
				default -> {
				}
			}
		}

		if (this.hasIris) {
			if (simple.equals("LightmapMixin") || simple.equals("ShadowFeatureRendererMixin")) {
				return false;
			}
		}

		if (this.hasDfuOptimizer && simple.equals("DataFixersMixin")) {
			return false;
		}

		return true;
	}

	@Override
	public void acceptTargets(Set<String> myTargets, Set<String> otherTargets) {
	}

	@Override
	public List<String> getMixins() {
		return null;
	}

	@Override
	public void preApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}

	@Override
	public void postApply(String targetClassName, ClassNode targetClass, String mixinClassName, IMixinInfo mixinInfo) {
	}
}
