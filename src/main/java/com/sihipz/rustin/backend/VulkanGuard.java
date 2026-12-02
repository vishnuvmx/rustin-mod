package com.sihipz.rustin.backend;

import com.mojang.renderpearl.api.device.DeviceInfo;
import com.mojang.renderpearl.api.device.GpuDevice;
import com.sihipz.rustin.Rustin;
import com.sihipz.rustin.compat.ModCompat;
import com.sihipz.rustin.config.RustinConfig;
import com.sihipz.rustin.nativebridge.RustinNative;
import com.sihipz.rustin.startup.StartupProfiler;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class VulkanGuard {
	public enum BackendState {
		UNINITIALIZED,
		ACTIVE_VULKAN,
		DISABLED_BY_CONFIG,
		DISABLED_MOD_CONFLICT,
		DISABLED_NON_VULKAN,
		DISABLED_MISSING_REQUIREMENTS,
		DISABLED_NATIVE_LOAD_FAILED
	}

	private static volatile BackendState state = BackendState.UNINITIALIZED;
	private static volatile String disableReason = "Renderer not initialized yet";
	private static volatile DeviceInfo deviceInfo;

	private VulkanGuard() {
	}

	public static boolean isActive() {
		return state == BackendState.ACTIVE_VULKAN;
	}

	public static BackendState getState() {
		return state;
	}

	public static String getDisableReason() {
		return disableReason;
	}

	public static DeviceInfo getDeviceInfo() {
		return deviceInfo;
	}

	public static synchronized void onRendererInitialized(GpuDevice device) {
		StartupProfiler.markVulkanInit();
		if (device == null) {
			disable(BackendState.DISABLED_NON_VULKAN, "GpuDevice was null during RenderSystem.initRenderer");
			return;
		}

		DeviceInfo info = device.getDeviceInfo();
		deviceInfo = info;
		RustinConfig config = RustinConfig.get();
		if (!ModCompat.isInitialized()) {
			ModCompat.detectAndApply(config);
		}

		if (ModCompat.hasFullDisableConflict()) {
			disable(BackendState.DISABLED_MOD_CONFLICT, ModCompat.getFullDisableReason());
			return;
		}

		if (!config.enabled) {
			disable(BackendState.DISABLED_BY_CONFIG, "Disabled in config/rustin.json (enabled = false)");
			return;
		}

		String backendName = info.backendName();
		if (!"Vulkan".equalsIgnoreCase(backendName)) {
			disable(
				BackendState.DISABLED_NON_VULKAN,
				"Active graphics backend is '" + backendName + "' (not Vulkan). "
					+ "Rustin is Vulkan-only and has cleanly disabled itself; vanilla rendering will run unmodified."
			);
			return;
		}

		if (!config.requiredVulkanExtensions.isEmpty()) {
			Set<String> available = info.underlyingExtensions();
			List<String> missing = new ArrayList<>();
			for (String ext : config.requiredVulkanExtensions) {
				if (ext != null && !ext.isBlank() && !available.contains(ext)) {
					missing.add(ext);
				}
			}
			if (!missing.isEmpty()) {
				disable(
					BackendState.DISABLED_MISSING_REQUIREMENTS,
					"Missing configured Vulkan extension(s): " + String.join(", ", missing)
				);
				return;
			}
		}

		if (!RustinNative.tryLoad()) {
			disable(
				BackendState.DISABLED_NATIVE_LOAD_FAILED,
				"Failed to initialize Rust native core (" + RustinNative.getLoadFailureReason() + ")"
			);
			return;
		}

		state = BackendState.ACTIVE_VULKAN;
		disableReason = null;

		if (config.logBackendDiagnostics) {
			Rustin.LOGGER.info(
				"Rustin ACTIVE on Vulkan | GPU: {} ({}, type={}, driver={}) | native ABI v{}",
				info.name(),
				info.vendorName(),
				info.type(),
				info.driverInfo(),
				RustinNative.getAbiVersion()
			);
		}
	}

	private static void disable(BackendState newState, String reason) {
		state = newState;
		disableReason = reason;
		Rustin.LOGGER.warn("Rustin disabled [{}]: {}", newState, reason);
	}
}
