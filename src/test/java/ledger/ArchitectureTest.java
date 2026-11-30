package ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/**
 * The hexagon's dependency rule, checked against the source (docs/adr/0005).
 *
 * <p>domain ← application ← adapter: each layer may depend only on the layers to its left. The domain
 * is also kept free of I/O and of concurrency primitives, because locking is the application's job.
 */
class ArchitectureTest {

    private static final Path SOURCES = Path.of("src/main/java/ledger");

    @Test
    void domainDependsOnNothingOutsideTheDomain() {
        assertEquals(List.of(), violations("domain", Pattern.compile("^import\\s+(static\\s+)?ledger\\.(application|adapter)\\.")));
    }

    @Test
    void domainDoesNoIoAndTakesNoLocks() {
        assertEquals(
                List.of(),
                violations(
                        "domain",
                        Pattern.compile("^import\\s+(java\\.io|java\\.nio|java\\.util\\.concurrent)\\.|\\bsynchronized\\b|\\bThread\\b")));
    }

    @Test
    void applicationDoesNotDependOnAdapters() {
        assertEquals(List.of(), violations("application", Pattern.compile("^import\\s+(static\\s+)?ledger\\.adapter\\.")));
    }

    /** Lines in {@code layer}'s sources that match {@code forbidden}, as "File.java:line: text". */
    private static List<String> violations(String layer, Pattern forbidden) {
        Path root = SOURCES.resolve(layer);
        List<Path> files = javaFiles(root);
        if (layer.equals("domain")) {
            assertFalse(files.isEmpty(), "no sources found under " + root + "; the check would pass vacuously");
        }
        List<String> found = new ArrayList<>();
        for (Path file : files) {
            List<String> lines = readLines(file);
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i).strip();
                boolean comment = line.startsWith("//") || line.startsWith("*") || line.startsWith("/*");
                if (!comment && forbidden.matcher(line).find()) {
                    found.add(SOURCES.relativize(file) + ":" + (i + 1) + ": " + line);
                }
            }
        }
        return found;
    }

    private static List<Path> javaFiles(Path root) {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.walk(root)) {
            return paths.filter(p -> p.toString().endsWith(".java")).sorted().toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static List<String> readLines(Path file) {
        try {
            return Files.readAllLines(file);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
