package com.sihipz.rustin.startup;

import com.sihipz.rustin.Rustin;
import com.sihipz.rustin.nativebridge.RustinNative;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.server.packs.PackType;
import net.minecraft.util.Util;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.ValueLayout;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class PersistentPackIndexCache {
	private static final int MAGIC = 0x52535449;
	private static final int FORMAT_VERSION = 1;

	private static final Path CACHE_FILE = FabricLoader.getInstance()
		.getConfigDir()
		.resolve("rustin-cache")
		.resolve("pack-index-v1.bin");

	private static final ConcurrentHashMap<PackKey, PackIndex> INDEXES = new ConcurrentHashMap<>();
	private static final AtomicBoolean INITIALIZED = new AtomicBoolean(false);
	private static final AtomicBoolean DIRTY = new AtomicBoolean(false);
	private static volatile boolean diskCacheLoaded = false;
	private static volatile long environmentFingerprint = 0L;

	private static final LongAdder cacheHits = new LongAdder();
	private static final LongAdder cacheMisses = new LongAdder();
	private static final LongAdder zipScansAvoided = new LongAdder();

	private PersistentPackIndexCache() {
	}

	public static void ensureInitialized() {
		if (!INITIALIZED.compareAndSet(false, true)) {
			return;
		}

		RustinNative.tryLoad();
		environmentFingerprint = computeEnvironmentFingerprint();
		loadFromDisk();
	}

	public static PackIndex getOrBuild(File file, String prefix, ZipFile zipFile) {
		ensureInitialized();
		String normalizedPrefix = prefix == null ? "" : prefix;
		PackKey key = new PackKey(
			file.getAbsolutePath(),
			file.length(),
			file.lastModified(),
			normalizedPrefix
		);

		PackIndex existing = INDEXES.get(key);
		if (existing != null) {
			cacheHits.increment();
			zipScansAvoided.increment();
			return existing;
		}

		cacheMisses.increment();
		PackIndex built = buildFromZip(zipFile, normalizedPrefix);
		INDEXES.put(key, built);
		DIRTY.set(true);
		return built;
	}

	public static void saveIfDirtyAsync() {
		if (!DIRTY.compareAndSet(true, false)) {
			return;
		}
		Util.backgroundExecutor().execute(PersistentPackIndexCache::saveToDisk);
	}

	public static Stats stats() {
		return new Stats(diskCacheLoaded, cacheHits.sum(), cacheMisses.sum(), zipScansAvoided.sum());
	}

	private static PackIndex buildFromZip(ZipFile zipFile, String prefix) {
		Map<PackType, Map<String, List<String>>> byType = new HashMap<>(4);
		for (PackType pt : PackType.values()) {
			byType.put(pt, new HashMap<>());
		}

		Enumeration<? extends ZipEntry> entries = zipFile.entries();
		while (entries.hasMoreElements()) {
			ZipEntry entry = entries.nextElement();
			if (entry.isDirectory()) {
				continue;
			}
			String name = entry.getName();
			if (!prefix.isEmpty()) {
				if (!name.startsWith(prefix)) {
					continue;
				}
				name = name.substring(prefix.length());
			}

			int firstSlash = name.indexOf('/');
			if (firstSlash <= 0) {
				continue;
			}
			String topDir = name.substring(0, firstSlash);
			PackType packType = null;
			for (PackType pt : PackType.values()) {
				if (pt.getDirectory().equals(topDir)) {
					packType = pt;
					break;
				}
			}
			if (packType == null) {
				continue;
			}

			int secondSlash = name.indexOf('/', firstSlash + 1);
			if (secondSlash <= firstSlash + 1) {
				continue;
			}
			String namespace = name.substring(firstSlash + 1, secondSlash);
			String relPath = name.substring(secondSlash + 1);
			if (relPath.isEmpty()) {
				continue;
			}

			byType.get(packType)
				.computeIfAbsent(namespace, k -> new ArrayList<>())
				.add(relPath);
		}

		return new PackIndex(byType);
	}

	private static void loadFromDisk() {
		if (!Files.isRegularFile(CACHE_FILE)) {
			return;
		}
		try {
			byte[] allBytes = Files.readAllBytes(CACHE_FILE);
			if (allBytes.length < 24) {
				return;
			}

			DataInputStream headerIn = new DataInputStream(new ByteArrayInputStream(allBytes, 0, 24));
			int magic = headerIn.readInt();
			int version = headerIn.readInt();
			long storedEnvHash = headerIn.readLong();
			long storedPayloadChecksum = headerIn.readLong();

			if (magic != MAGIC || version != FORMAT_VERSION) {
				return;
			}
			if (storedEnvHash != environmentFingerprint) {
				Rustin.LOGGER.info("Rustin pack index cache invalidated (mod list or game version changed); rebuilding.");
				return;
			}

			int payloadLen = allBytes.length - 24;
			long actualChecksum = hashBytes(allBytes, 24, payloadLen);
			if (actualChecksum != storedPayloadChecksum) {
				Rustin.LOGGER.warn("Rustin pack index cache checksum mismatch; rebuilding cleanly.");
				return;
			}

			DataInputStream in = new DataInputStream(new BufferedInputStream(new ByteArrayInputStream(allBytes, 24, payloadLen)));
			int packCount = in.readInt();
			for (int p = 0; p < packCount; p++) {
				String path = in.readUTF();
				long size = in.readLong();
				long mtime = in.readLong();
				String prefix = in.readUTF();

				Map<PackType, Map<String, List<String>>> byType = new HashMap<>(4);
				for (PackType pt : PackType.values()) {
					byType.put(pt, new HashMap<>());
				}

				int typeCount = in.readInt();
				for (int t = 0; t < typeCount; t++) {
					int typeOrdinal = in.readInt();
					PackType pt = (typeOrdinal >= 0 && typeOrdinal < PackType.values().length)
						? PackType.values()[typeOrdinal]
						: null;
					int nsCount = in.readInt();
					for (int n = 0; n < nsCount; n++) {
						String ns = in.readUTF();
						int entryCount = in.readInt();
						List<String> list = new ArrayList<>(entryCount);
						for (int e = 0; e < entryCount; e++) {
							list.add(in.readUTF());
						}
						if (pt != null) {
							byType.get(pt).put(ns, list);
						}
					}
				}

				INDEXES.put(new PackKey(path, size, mtime, prefix), new PackIndex(byType));
			}

			diskCacheLoaded = true;
			Rustin.LOGGER.info("Loaded persistent Rustin pack index cache ({} packs verified via FNV-1a64).", packCount);
		} catch (Exception e) {
			INDEXES.clear();
			Rustin.LOGGER.warn("Failed to read persistent pack index cache; will rebuild.", e);
		}
	}

	private static void saveToDisk() {
		try {
			Files.createDirectories(CACHE_FILE.getParent());
			ByteArrayOutputStream payloadBuf = new ByteArrayOutputStream(65536);
			try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(payloadBuf))) {
				List<Map.Entry<PackKey, PackIndex>> snapshot = new ArrayList<>(INDEXES.entrySet());
				out.writeInt(snapshot.size());
				for (Map.Entry<PackKey, PackIndex> entry : snapshot) {
					PackKey k = entry.getKey();
					PackIndex idx = entry.getValue();
					out.writeUTF(k.path());
					out.writeLong(k.size());
					out.writeLong(k.mtime());
					out.writeUTF(k.prefix());

					Map<PackType, Map<String, List<String>>> byType = idx.byType();
					out.writeInt(byType.size());
					for (Map.Entry<PackType, Map<String, List<String>>> te : byType.entrySet()) {
						out.writeInt(te.getKey().ordinal());
						Map<String, List<String>> nsMap = te.getValue();
						out.writeInt(nsMap.size());
						for (Map.Entry<String, List<String>> ne : nsMap.entrySet()) {
							out.writeUTF(ne.getKey());
							List<String> files = ne.getValue();
							out.writeInt(files.size());
							for (String rel : files) {
								out.writeUTF(rel);
							}
						}
					}
				}
			}

			byte[] payload = payloadBuf.toByteArray();
			long checksum = hashBytes(payload, 0, payload.length);

			Path tmp = CACHE_FILE.resolveSibling(CACHE_FILE.getFileName() + ".tmp");
			try (DataOutputStream fileOut = new DataOutputStream(new BufferedOutputStream(Files.newOutputStream(tmp)))) {
				fileOut.writeInt(MAGIC);
				fileOut.writeInt(FORMAT_VERSION);
				fileOut.writeLong(environmentFingerprint);
				fileOut.writeLong(checksum);
				fileOut.write(payload);
			}
			Files.move(tmp, CACHE_FILE, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
		} catch (Exception e) {
			Rustin.LOGGER.warn("Failed to persist Rustin pack index cache", e);
		}
	}

	private static long computeEnvironmentFingerprint() {
		List<String> mods = new ArrayList<>();
		for (ModContainer mod : FabricLoader.getInstance().getAllMods()) {
			mods.add(mod.getMetadata().getId() + "=" + mod.getMetadata().getVersion().getFriendlyString());
		}
		Collections.sort(mods);
		byte[] bytes = String.join("\n", mods).getBytes(StandardCharsets.UTF_8);
		return hashBytes(bytes, 0, bytes.length);
	}

	private static long hashBytes(byte[] bytes, int offset, int length) {
		if (length <= 0) {
			return 0xcbf29ce484222325L;
		}
		if (RustinNative.isLoaded()) {
			try (Arena arena = Arena.ofConfined()) {
				MemorySegment seg = arena.allocate(length);
				MemorySegment.copy(bytes, offset, seg, ValueLayout.JAVA_BYTE, 0, length);
				return RustinNative.hashBytesFnv1a64(seg, length);
			}
		}

		long hash = 0xcbf29ce484222325L;
		for (int i = offset, end = offset + length; i < end; i++) {
			hash ^= (bytes[i] & 0xFFL);
			hash *= 0x100000001b3L;
		}
		return hash;
	}

	public record PackKey(String path, long size, long mtime, String prefix) {
	}

	public record PackIndex(Map<PackType, Map<String, List<String>>> byType) {
		public Set<String> namespaces(PackType type) {
			Map<String, List<String>> map = byType.get(type);
			if (map == null || map.isEmpty()) {
				return Set.of();
			}
			return new HashSet<>(map.keySet());
		}

		public List<String> filesInNamespace(PackType type, String namespace) {
			Map<String, List<String>> map = byType.get(type);
			if (map == null) {
				return List.of();
			}
			List<String> list = map.get(namespace);
			return list != null ? list : List.of();
		}
	}

	public record Stats(boolean diskCacheLoaded, long cacheHits, long cacheMisses, long zipScansAvoided) {
	}
}
