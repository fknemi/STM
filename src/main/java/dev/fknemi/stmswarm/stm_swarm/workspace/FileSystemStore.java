package dev.fknemi.stmswarm.stm_swarm.workspace;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

public final class FileSystemStore implements CodebaseStore {

	private final Path root;

	private final List<PathMatcher> includes;

	private final List<PathMatcher> excludes;

	private final long maxBytes;

	public FileSystemStore(Path root, List<String> includeGlobs, List<String> excludeGlobs, long maxBytes) {
		this.root = root.toAbsolutePath().normalize();
		if (!Files.isDirectory(this.root)) {
			throw new IllegalArgumentException("Workspace root is not a directory: " + this.root);
		}
		this.includes = compile(includeGlobs);
		this.excludes = compile(excludeGlobs);
		this.maxBytes = maxBytes;
	}

	@Override
	public Set<String> index() {
		try (Stream<Path> walk = Files.walk(root)) {
			Set<String> keys = new LinkedHashSet<>();
			walk.filter(Files::isRegularFile)
				.map(path -> root.relativize(path).toString().replace('\\', '/'))
				.filter(this::included)
				.sorted()
				.forEach(keys::add);
			return keys;
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Cannot scan the workspace at " + root, ex);
		}
	}

	@Override
	public String read(String key) {
		Path path = resolve(key);
		try {
			if (Files.size(path) > maxBytes) {
				throw new IllegalArgumentException("File exceeds the configured size cap: " + key);
			}
			return Files.readString(path, StandardCharsets.UTF_8);
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Cannot read " + key, ex);
		}
	}

	@Override
	public String hash(String key) {
		return Hashes.sha256(read(key));
	}

	@Override
	public void create(String key, String content) {
		Path path = resolve(key);
		if (Files.exists(path)) {
			throw new IllegalArgumentException("Key already defined: " + key);
		}
		writeAtomically(path, content);
	}

	@Override
	public void apply(Map<String, String> staged) {
		Map<Path, String> originals = new LinkedHashMap<>();
		List<Path> temps = new ArrayList<>();
		List<Path> moved = new ArrayList<>();
		try {
			for (Map.Entry<String, String> entry : staged.entrySet()) {
				Path target = resolve(entry.getKey());
				originals.put(target, Files.exists(target) ? Files.readString(target, StandardCharsets.UTF_8) : null);
				temps.add(writeTemp(target, entry.getValue()));
			}
			for (int i = 0; i < temps.size(); i++) {
				Path target = resolve(staged.keySet().stream().toList().get(i));
				Files.move(temps.get(i), target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
				moved.add(target);
			}
		}
		catch (Exception ex) {
			rollback(moved, originals);
			if (ex instanceof RuntimeException runtime) {
				throw runtime;
			}
			throw new UncheckedIOException("Cannot apply the transaction", (IOException) ex);
		}
		finally {
			for (Path temp : temps) {
				try {
					Files.deleteIfExists(temp);
				}
				catch (IOException ignored) {
				}
			}
		}
	}

	private Path writeTemp(Path target, String content) throws IOException {
		Path parent = target.getParent();
		if (parent != null) {
			Files.createDirectories(parent);
		}
		Path temp = Files.createTempFile(parent, ".stm-swarm", ".tmp");
		Files.writeString(temp, content, StandardCharsets.UTF_8);
		return temp;
	}

	private void rollback(List<Path> moved, Map<Path, String> originals) {
		for (Path target : moved) {
			try {
				String original = originals.get(target);
				if (original == null) {
					Files.deleteIfExists(target);
				}
				else {
					Files.writeString(target, original, StandardCharsets.UTF_8);
				}
			}
			catch (IOException ignored) {
			}
		}
	}

	public Path root() {
		return root;
	}

	private Path resolve(String key) {
		Path candidate = root.resolve(key).normalize();
		if (!candidate.startsWith(root)) {
			throw new IllegalArgumentException("Key escapes the workspace root: " + key);
		}
		if (Files.exists(candidate, LinkOption.NOFOLLOW_LINKS) && Files.isSymbolicLink(candidate)) {
			throw new IllegalArgumentException("Refusing to follow a symbolic link: " + key);
		}
		return candidate;
	}

	private void writeAtomically(Path path, String content) {
		try {
			Path parent = path.getParent();
			if (parent != null) {
				Files.createDirectories(parent);
			}
			Path temp = Files.createTempFile(parent, ".stm-swarm", ".tmp");
			Files.writeString(temp, content, StandardCharsets.UTF_8);
			try {
				Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
			}
			catch (IOException atomicFailed) {
				Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING);
			}
		}
		catch (IOException ex) {
			throw new UncheckedIOException("Cannot write " + path, ex);
		}
	}

	private boolean included(String key) {
		boolean matches = includes.isEmpty() || matchesAny(includes, key);
		return matches && !matchesAny(excludes, key);
	}

	private static boolean matchesAny(List<PathMatcher> matchers, String key) {
		Path direct = Path.of(key);
		Path rooted = Path.of(".", key);
		return matchers.stream().anyMatch(matcher -> matcher.matches(direct) || matcher.matches(rooted));
	}

	private static List<PathMatcher> compile(List<String> globs) {
		return globs.stream().map(glob -> FileSystems.getDefault().getPathMatcher("glob:" + glob)).toList();
	}

}
