// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.UnknownHostException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** Fetching a big file over a bad line, without any line. And links to models. */
public class FetchTest {
    private static final byte[] WHOLE = "a model of a few gigabytes".getBytes();

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private final List<String> events = new ArrayList<>();
    private final List<Integer> waits = new ArrayList<>();
    private File part;
    private File file;
    private String hash;
    private int tries;
    private boolean stopped;

    @Before
    public void setUp() throws IOException {
        part = new File(folder.getRoot(), "x.part");
        file = new File(folder.getRoot(), "x.litertlm");
        File known = folder.newFile();
        Files.write(known.toPath(), WHOLE);
        hash = ModelFiles.hash(known);
    }

    private Fetch.Result fetch(Fetch.Line line) {
        return Fetch.run(part, file, WHOLE.length, hash, line, waits::add, () -> stopped, events::add);
    }

    private static void add(File part, int bytes) throws IOException {
        int from = (int) part.length();
        try (FileOutputStream out = new FileOutputStream(part, true)) {
            out.write(Arrays.copyOfRange(WHOLE, from, Math.min(WHOLE.length, from + bytes)));
        }
    }

    @Test
    public void aLineThatKeepsDroppingStillBringsTheWholeFile() throws IOException {
        Fetch.Result result = fetch(to -> {
            add(to, 5);
            if (++tries % 2 == 0) {
                throw new IOException("reset");
            }
        });
        assertEquals(Fetch.End.READY, result.end());
        assertArrayEquals(WHOLE, Files.readAllBytes(file.toPath()));
        assertFalse(part.exists());
        assertEquals("progress each time, so it never waits long", List.of(5, 5, 5, 5, 5), waits);
        assertTrue(events.get(1), events.get(1).startsWith("It stopped: reset (IOException) Trying again in 5"));
    }

    @Test
    public void itGivesUpAfterManyTriesInVainAndKeepsWhatItHas() throws IOException {
        add(part, 7);
        Fetch.Result result = fetch(to -> {
            throw new UnknownHostException("huggingface.co");
        });
        assertEquals(Fetch.End.FAILED, result.end());
        assertTrue(result.why(), result.why().startsWith("The address could not be found."));
        assertEquals(List.of(5, 10, 20, 40, 60, 120, 120, 120), waits);
        assertEquals(7, part.length());
    }

    @Test
    public void aServerThatSaysNoIsNotAskedAgainButABusyOneIs() {
        Fetch.Result no = fetch(to -> {
            tries++;
            throw Fetch.Refused.by(404);
        });
        assertEquals(1, tries);
        assertTrue(no.why(), no.why().contains("404"));
        assertEquals(Fetch.End.READY, fetch(to -> {
            if (tries++ < 3) {
                throw Fetch.Refused.by(503);
            }
            add(to, 99);
        }).end());
    }

    @Test
    public void anotherFileIsThrownAway() {
        Fetch.Result result = fetch(to -> Files.write(to.toPath(), new byte[WHOLE.length]));
        assertEquals(Fetch.End.FAILED, result.end());
        assertFalse(part.exists() || file.exists());
    }

    @Test
    public void aPauseKeepsWhatIsInAndIsNoFailure() {
        assertEquals(Fetch.End.STOPPED, fetch(to -> {
            add(to, 10);
            stopped = true;
            throw new IOException("Stopped.");
        }).end());
        assertEquals(10, part.length());
        assertTrue(events.isEmpty());
        stopped = false;
        assertEquals(Fetch.End.READY, fetch(to -> add(to, 99)).end());
    }

    @Test
    public void aLinkToAModelIsReadAndOthersAreRefused() {
        assertEquals(new Finder.Link("maker/model-4B", "main", ""), Finder.read(" https://huggingface.co/maker/model-4B "));
        assertEquals(new Finder.Link("maker/m", "main", "a.litertlm"),
                Finder.read("https://huggingface.co/maker/m/resolve/main/a.litertlm?download=true"));
        assertEquals(new Finder.Link("maker/m", "main", ""), Finder.read("https://huggingface.co/maker/m/tree/main"));
        for (String bad : new String[] {"", "maker/model", "http://huggingface.co/maker/m", "https://huggingface.co.evil.example/maker/m",
                "https://evil.example/https://huggingface.co/maker/m", "https://huggingface.co/maker/m/blob/main/a.gguf",
                "https://huggingface.co/maker/../m", "https://huggingface.co/maker", "https://huggingface.co/a/b\nhttps://x"}) {
            assertThrows(bad, IllegalArgumentException.class, () -> Finder.read(bad));
        }
    }
}
