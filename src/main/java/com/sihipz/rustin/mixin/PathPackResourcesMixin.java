package com.sihipz.rustin.mixin;

import com.sihipz.rustin.config.RustinConfig;
import com.sihipz.rustin.startup.PathPackDirectoryCache;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.PathPackResources;
import net.minecraft.server.packs.resources.IoSupplier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;
import java.util.List;
import java.util.Set;

@Mixin(PathPackResources.class)
public abstract class PathPackResourcesMixin {
	@Shadow
	@Final
	private Path root;

	@Inject(method = "getNamespaces", at = @At("HEAD"), cancellable = true)
	private void rustin$getNamespacesCached(PackType type, CallbackInfoReturnable<Set<String>> cir) {
		RustinConfig cfg = RustinConfig.get();
		if (!cfg.enabled || !cfg.persistentPackIndexCacheEnabled) {
			return;
		}
		cir.setReturnValue(PathPackDirectoryCache.getNamespaces(this.root, type));
	}

	@Inject(method = "listResources", at = @At("HEAD"), cancellable = true)
	private void rustin$listResourcesCached(
		PackType type,
		String namespace,
		String path,
		PackResources.ResourceOutput output,
		CallbackInfo ci
	) {
		RustinConfig cfg = RustinConfig.get();
		if (!cfg.enabled || !cfg.persistentPackIndexCacheEnabled) {
			return;
		}

		List<PathPackDirectoryCache.Entry> files = PathPackDirectoryCache.getNamespaceFiles(this.root, type, namespace);
		if (files.isEmpty()) {
			ci.cancel();
			return;
		}

		String pathPrefix = path.isEmpty() ? "" : (path.endsWith("/") ? path : path + "/");
		for (int i = 0, len = files.size(); i < len; i++) {
			PathPackDirectoryCache.Entry entry = files.get(i);
			String rel = entry.relativePath();
			if (!pathPrefix.isEmpty() && !rel.startsWith(pathPrefix)) {
				continue;
			}
			Identifier id = Identifier.tryBuild(namespace, rel);
			if (id != null) {
				output.accept(id, IoSupplier.create(entry.filePath()));
			}
		}

		ci.cancel();
	}
}
