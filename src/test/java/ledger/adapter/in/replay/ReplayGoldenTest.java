package ledger.adapter.in.replay;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * The whole printed report, pinned. Every number in src/test/resources/golden/replay.txt was derived
 * by hand before the code existed and checked independently. If this fails, the code changed behaviour:
 * find out why before touching the golden file.
 */
class ReplayGoldenTest {

    // SPEC: R7, R8
    @Test
    void theReplayPrintsExactlyTheGoldenReport() throws IOException {
        assertEquals(golden(), ReplayMain.report());
    }

    /** Read from the classpath, so the test doesn't depend on the directory it runs from. */
    private static String golden() throws IOException {
        try (InputStream in = ReplayGoldenTest.class.getResourceAsStream("/golden/replay.txt")) {
            if (in == null) {
                throw new IOException("golden/replay.txt is not on the test classpath");
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    // SPEC: X5
    @Test
    void theReplayIsDeterministic() {
        assertEquals(ReplayMain.report(), ReplayMain.report());
    }
}
