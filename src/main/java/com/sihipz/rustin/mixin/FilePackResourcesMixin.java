package com.sihipz.rustin.mixin;

import com.sihipz.rustin.config.RustinConfig;
import com.sihipz.rustin.startup.PersistentPackIndexCache;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.IoSupplier;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.File;
import java.io.InputStream;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

@Mixin(FilePackResources.class)
public abstract class FilePackResourcesMixin {
	@Shadow
	@Final
	private FilePackResources.SharedZipFileAccess zipFileAccess;

	@Shadow
	@Final
	private String prefix;

	@Inject(method = "getNamespaces", at = @At("HEAD"), cancellable = true)
	private void rustin$getNamespacesIndexed(PackType type, CallbackInfoReturnable<Set<String>> cir) {
		RustinConfig cfg = RustinConfig.get();
		if (!cfg.enabled || !cfg.persistentPackIndexCacheEnabled) {
			return;
		}
		File file = this.zipFileAccess.file;
		ZipFile zip = this.zipFileAccess.getOrCreateZipFile();
		if (file == null || zip == null) {
			return;
		}
		PersistentPackIndexCache.PackIndex index = PersistentPackIndexCache.getOrBuild(file, this.prefix, zip);
		cir.setReturnValue(index.namespaces(type));
	}

	@Inject(method = "listResources", at = @At("HEAD"), cancellable = true)
	private void rustin$listResourcesIndexed(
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
		File file = this.zipFileAccess.file;
		ZipFile zip = this.zipFileAccess.getOrCreateZipFile();
		if (file == null || zip == null) {
			return;
		}

		PersistentPackIndexCache.PackIndex index = PersistentPackIndexCache.getOrBuild(file, this.prefix, zip);
		List<String> files = index.filesInNamespace(type, namespace);
		if (files.isEmpty()) {
			ci.cancel();
			return;
		}

		String pathPrefix = path.isEmpty() ? "" : (path.endsWith("/") ? path : path + "/");
		String zipDirPrefix = (this.prefix == null ? "" : this.prefix)
			+ type.getDirectory() + "/" + namespace + "/";

		for (int i = 0, len = files.size(); i < len; i++) {
			String relPath = files.get(i);
			if (!pathPrefix.isEmpty() && !relPath.startsWith(pathPrefix)) {
				continue;
			}
			Identifier id = Identifier.tryBuild(namespace, relPath);
			if (id == null) {
				continue;
			}
			String fullEntryName = zipDirPrefix + relPath;
			ZipEntry entry = zip.getEntry(fullEntryName);
			if (entry != null) {
				output.accept(id, IoSupplier.create(zip, entry));
			}
		}

		ci.cancel();
	}
}
