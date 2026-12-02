package com.sihipz.rustin.startup;

import net.minecraft.server.packs.PackType;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

public final class PathPackDirectoryCache {
	private static final ConcurrentHashMap<NamespaceKey, List<Entry>> FILE_CACHE = new ConcurrentHashMap<>();
	private static final ConcurrentHashMap<RootTypeKey, Set<String>> NAMESPACE_CACHE = new ConcurrentHashMap<>();

	private PathPackDirectoryCache() {
	}

	public static void invalidateAll() {
		FILE_CACHE.clear();
		NAMESPACE_CACHE.clear();
	}

	public static Set<String> getNamespaces(Path root, PackType type) {
		RootTypeKey key = new RootTypeKey(root, type);
		Set<String> cached = NAMESPACE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}

		Path typeDir = root.resolve(type.getDirectory());
		Set<String> result = new HashSet<>();
		if (Files.isDirectory(typeDir)) {
			try (DirectoryStream<Path> stream = Files.newDirectoryStream(typeDir)) {
				for (Path child : stream) {
					if (Files.isDirectory(child)) {
						String name = child.getFileName().toString();
						if (name.equals(name.toLowerCase(Locale.ROOT))) {
							result.add(name);
						}
					}
				}
			} catch (IOException ignored) {
			}
		}

		Set<String> immutable = Set.copyOf(result);
		NAMESPACE_CACHE.put(key, immutable);
		return immutable;
	}

	public static List<Entry> getNamespaceFiles(Path root, PackType type, String namespace) {
		NamespaceKey key = new NamespaceKey(root, type, namespace);
		List<Entry> cached = FILE_CACHE.get(key);
		if (cached != null) {
			return cached;
		}

		Path nsDir = root.resolve(type.getDirectory()).resolve(namespace);
		List<Entry> files = new ArrayList<>();
		if (Files.isDirectory(nsDir)) {
			try (Stream<Path> walk = Files.walk(nsDir)) {
				walk.forEach(p -> {
					if (Files.isRegularFile(p)) {
						String rel = nsDir.relativize(p).toString().replace('\\', '/');
						files.add(new Entry(rel, p));
					}
				});
			} catch (IOException ignored) {
			}
		}

		FILE_CACHE.put(key, files);
		return files;
	}

	private record RootTypeKey(Path root, PackType type) {
	}

	private record NamespaceKey(Path root, PackType type, String namespace) {
	}

	public record Entry(String relativePath, Path filePath) {
	}
}
