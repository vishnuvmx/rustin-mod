package com.sihipz.rustin;

import com.sihipz.rustin.command.RustinCommands;
import com.sihipz.rustin.compat.ModCompat;
import com.sihipz.rustin.config.RustinConfig;
import com.sihipz.rustin.startup.StartupProfiler;
import net.fabricmc.api.ClientModInitializer;

public class RustinClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		StartupProfiler.markClientInit();
		RustinConfig.load();
		ModCompat.detectAndApply(RustinConfig.get());
		RustinCommands.register();
		Rustin.LOGGER.info("Rustin client initialized; awaiting RenderPearl backend detection.");
	}
}
