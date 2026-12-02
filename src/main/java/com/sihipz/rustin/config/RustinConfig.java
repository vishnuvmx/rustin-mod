package com.sihipz.rustin.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.sihipz.rustin.Rustin;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public final class RustinConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path CONFIG_PATH = FabricLoader.getInstance()
		.getConfigDir()
		.resolve(Rustin.MOD_ID + ".json");

	private static volatile RustinConfig instance = new RustinConfig();

	public boolean enabled = true;

	public List<String> requiredVulkanExtensions = new ArrayList<>();

	public boolean nativeVisGraphEnabled = true;

	public boolean nativeFrustumCullingEnabled = true;

	public boolean lightmapCachingEnabled = true;

	public boolean sectionLightCacheEnabled = true;

	public boolean nativeFaceCullPrepassEnabled = true;

	public boolean vulkanRenderPassDedupEnabled = true;

	public boolean nativeCloudMeshingEnabled = true;

	public boolean shadowOptimizationEnabled = true;

	public boolean postProcessOptimizationEnabled = true;

	public boolean asyncDfuOptimizationEnabled = true;

	public boolean persistentPackIndexCacheEnabled = true;

	public boolean startupProfilingEnabled = true;

	public boolean exportStartupProfileJson = false;

	public boolean asyncKeypairEnabled = true;

	public boolean fastWorldLoadEnabled = true;

	public int playerSpawnChunkRadius = 1;

	public boolean logBackendDiagnostics = true;

	public static RustinConfig get() {
		return instance;
	}

	public static void load() {
		if (Files.exists(CONFIG_PATH)) {
			try (Reader reader = Files.newBufferedReader(CONFIG_PATH)) {
				RustinConfig loaded = GSON.fromJson(reader, RustinConfig.class);
				if (loaded != null) {
					if (loaded.requiredVulkanExtensions == null) {
						loaded.requiredVulkanExtensions = new ArrayList<>();
					}
					instance = loaded;
					return;
				}
			} catch (Exception e) {
				Rustin.LOGGER.warn("Failed to read {}; using defaults.", CONFIG_PATH, e);
			}
		}

		instance = new RustinConfig();
		save();
	}

	public static void save() {
		try {
			Files.createDirectories(CONFIG_PATH.getParent());
			try (Writer writer = Files.newBufferedWriter(CONFIG_PATH)) {
				GSON.toJson(instance, writer);
			}
		} catch (IOException e) {
			Rustin.LOGGER.warn("Failed to write {}.", CONFIG_PATH, e);
		}
	}
}
