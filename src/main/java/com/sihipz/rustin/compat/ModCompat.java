package com.sihipz.rustin.compat;

import com.sihipz.rustin.Rustin;
import com.sihipz.rustin.config.RustinConfig;
import net.fabricmc.loader.api.FabricLoader;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class ModCompat {
	private static volatile boolean initialized = false;
	private static volatile boolean fullDisableConflict = false;
	private static volatile String fullDisableReason = null;
	private static volatile boolean sodiumLoaded = false;
	private static volatile List<String> activeNotes = List.of();
	private static volatile List<String> shortTags = List.of();

	private ModCompat() {
	}

	public static synchronized void detectAndApply(RustinConfig config) {
		FabricLoader loader = FabricLoader.getInstance();
		List<String> notes = new ArrayList<>();
		List<String> tags = new ArrayList<>();
		fullDisableConflict = false;
		fullDisableReason = null;
		sodiumLoaded = false;

		if (loader.isModLoaded("vulkanmod")) {
			fullDisableConflict = true;
			fullDisableReason = "VulkanMod replaces Minecraft's entire Vulkan backend; Rustin has cleanly disabled itself.";
			notes.add("vulkanmod: full disable");
			tags.add("vulkanmod (disabled)");
		}

		if (loader.isModLoaded("sodium") || loader.isModLoaded("embeddium")) {
			sodiumLoaded = true;
			config.nativeVisGraphEnabled = false;
			config.nativeFrustumCullingEnabled = false;
			config.sectionLightCacheEnabled = false;
			config.nativeFaceCullPrepassEnabled = false;
			notes.add("sodium/embeddium: yielded terrain meshing & culling hooks; keeping Vulkan render-pass dedup, lightmap, cloud, shadow, and post-process optimizations");
			tags.add(loader.isModLoaded("sodium") ? "sodium" : "embeddium");
		}

		if (loader.isModLoaded("iris") || loader.isModLoaded("oculus") || loader.isModLoaded("vitrail")) {
			config.lightmapCachingEnabled = false;
			config.shadowOptimizationEnabled = false;
			notes.add("iris/oculus/vitrail: yielded lightmap & shadow hooks for shaderpack compatibility");
			if (loader.isModLoaded("iris")) tags.add("iris");
			if (loader.isModLoaded("oculus")) tags.add("oculus");
			if (loader.isModLoaded("vitrail")) tags.add("vitrail");
		}

		if (loader.isModLoaded("immediatelyfast")) {
			notes.add("immediatelyfast: compatible (coexisting on Vulkan render pass)");
			tags.add("immediatelyfast");
		}

		activeNotes = Collections.unmodifiableList(notes);
		shortTags = Collections.unmodifiableList(tags);
		initialized = true;

		if (!notes.isEmpty()) {
			Rustin.LOGGER.info("Rustin compatibility adjustments applied: {}", String.join(" | ", notes));
		}
	}

	public static boolean isSodiumLoaded() {
		return sodiumLoaded;
	}

	public static List<String> getShortTags() {
		return shortTags;
	}

	public static boolean isInitialized() {
		return initialized;
	}

	public static boolean hasFullDisableConflict() {
		return fullDisableConflict;
	}

	public static String getFullDisableReason() {
		return fullDisableReason;
	}

	public static List<String> getActiveNotes() {
		return activeNotes;
	}
}
