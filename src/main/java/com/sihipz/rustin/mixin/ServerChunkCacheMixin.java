package com.sihipz.rustin.mixin;

import com.sihipz.rustin.config.RustinConfig;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(ServerChunkCache.class)
public abstract class ServerChunkCacheMixin {
	@ModifyVariable(
		method = "addTicketAndLoadWithRadius",
		at = @At("HEAD"),
		argsOnly = true,
		index = 3
	)
	private int rustin$clampPlayerSpawnRadius(int radius, TicketType ticketType, ChunkPos chunkPos) {
		if (ticketType != TicketType.PLAYER_SPAWN) {
			return radius;
		}
		RustinConfig cfg = RustinConfig.get();
		if (!cfg.enabled || !cfg.fastWorldLoadEnabled) {
			return radius;
		}
		int target = Math.max(1, Math.min(cfg.playerSpawnChunkRadius, radius));
		return target;
	}
}
