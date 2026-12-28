// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;

import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import app.ownbridge.bench.Score.Mark;

/** The bench on a phone. No AI answers here: the virtual phone has none, and the build holds no key. */
@RunWith(AndroidJUnit4.class)
public class BenchTest {
    private final Context app = InstrumentationRegistry.getInstrumentation().getTargetContext();
    private final Material material = new Material(app);
    private final List<Lists.Item> items = material.list(Job.NOTIFICATIONS).items;

    @After
    public void cleanUp() {
        app.getSharedPreferences("marks", Context.MODE_PRIVATE).edit().clear().commit();
        app.getSharedPreferences("finals", Context.MODE_PRIVATE).edit().clear().commit();
        material.eraseResults();
        new File(app.getFilesDir(), "prompts.txt").delete();
        new File(app.getFilesDir(), "own-models.txt").delete();
        openModels().forEach(new Downloads(app)::delete);
        app.getSharedPreferences("downloads", Context.MODE_PRIVATE).edit().clear().commit();
    }

    private List<Models.Model> openModels() {
        return material.models().stream().filter(each -> each.kind() == Models.Kind.OPEN).toList();
    }

    @Test
    public void everyPageOpens() {
        for (Class<?> page : List.of(MainActivity.class, MarkActivity.class, KeyActivity.class, FilterActivity.class,
                RunActivity.class, ResultsActivity.class, DownloadsActivity.class, GmailActivity.class)) {
            try (ActivityScenario<Page> scenario = ActivityScenario.launch(new Intent(app, page))) {
                scenario.onActivity(open -> assertTrue(page.getName(), open.page.getChildCount() > 3));
            }
        }
    }

    @Test
    public void marksAreKeptAndCanBePutBack() {
        Marks marks = new Marks(app);
        marks.set(items.get(0), Mark.MUST_SEE);
        marks.set(items.get(1), Mark.NICE_TO_SEE);
        marks.set(items.get(119), Mark.SILENT);
        String text = marks.asText(items);
        app.getSharedPreferences("marks", Context.MODE_PRIVATE).edit().clear().commit();
        assertNull(marks.of(items.get(0)));
        assertEquals(3, new Marks(app).putBack("Pasted:\n" + text + " n002.0=m", items));
        assertEquals(Mark.MUST_SEE, marks.of(items.get(0)));
        assertEquals(Mark.NICE_TO_SEE, marks.of(items.get(1)));
        assertEquals(Mark.SILENT, marks.of(items.get(119)));
        assertEquals(3, marks.all(items).size());
    }

    /** Android has another matcher than the computer that runs the plain tests, so the filter is tried here too. */
    @Test
    public void theFilterWorksOnThePhoneItself() {
        assertEquals("Card [number], naar [number] voor", Mask.mask("Card 4111 1111 1111 1111, naar NL91 ABNA 0417 1643 00 voor"));
        assertEquals("Klik [link] of mail [address]", Mask.mask("Klik https://bank.example/login?t=abc of mail jan@post.example"));
        assertEquals("[code] wachtwoord is [password]", Mask.mask("AB7 4RK 28 wachtwoord is tulp"));
        assertEquals("See you at 18:05 on platform 5b.", Mask.mask("See you at 18:05 on platform 5b."));
        FilterScore score = new FilterScore();
        for (Lists.Item item : material.list(Job.FILTER).part(false, 999)) {
            score.add(item, Mask.find(item.planted().text), LoginCodes.mayHold(item.planted().text));
        }
        assertEquals(score.report(true), 0, score.fixedLeaks());
        for (String piece : new String[] {"A-", "Sale-Now-", "=", "-", "a", "1 ", "a1-", "a.b.", "Ab ", "1234 ab "}) {
            long start = SystemClock.elapsedRealtime();
            Mask.mask(piece.repeat(10_000 / piece.length()));
            long ms = SystemClock.elapsedRealtime() - start;
            assertTrue("too slow on " + piece + ": " + ms + " ms", ms < 5_000);
        }
    }

    @Test
    public void aSecondTapDoesNotMarkTheNextOne() {
        try (ActivityScenario<MarkActivity> scenario = ActivityScenario.launch(new Intent(app, MarkActivity.class))) {
            SystemClock.sleep(700);
            scenario.onActivity(open -> {
                android.view.View silent = null;
                for (int i = 0; i < open.page.getChildCount(); i++) {
                    if (open.page.getChildAt(i) instanceof android.widget.Button button && button.getText().toString().equals("Silent")) {
                        silent = button;
                    }
                }
                silent.performClick();
                silent.performClick();
            });
            assertEquals(1, new Marks(app).all(items).size());
        }
    }

    @Test
    public void newerPromptsAreUsedAndDamagedOnesAreNot() throws Exception {
        String own = material.prompts().version;
        File fetched = new File(app.getFilesDir(), "prompts.txt");
        String text;
        try (var in = app.getAssets().open("prompts.txt")) {
            text = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        Files.write(fetched.toPath(), text.replaceFirst("version: [0-9]+", "version: 900").getBytes(StandardCharsets.UTF_8));
        assertEquals("900", material.prompts().version);
        Files.write(fetched.toPath(), "damaged".getBytes(StandardCharsets.UTF_8));
        assertEquals(own, material.prompts().version);
    }

    @Test
    public void aClaudeWithoutAKeyGivesAResultThatSaysSo() throws Exception {
        KeyBox.forget(app);
        Models.Model haiku = material.models().stream().filter(model -> !model.isOnPhone()).findFirst().orElseThrow();
        Prompts prompts = material.prompts();
        Runner runner = new Runner(app, words -> { });
        runner.run(List.of(new Runner.Round(Job.EMAILS, haiku, prompts.of(Job.EMAILS).get(0), false, false, 5)), prompts);
        assertTrue(material.results(true), material.results(true).contains("Put in the AI key first."));
    }

    @Test
    public void theSameNotificationsAreScoredWithAndWithoutTheFilter() {
        Models.Model model = material.models().get(0);
        Prompts.Prompt prompt = material.prompts().of(Job.NOTIFICATIONS).get(0);
        for (Lists.Item item : items) {
            String text = item.planted().text;
            assertEquals(item.id(), LoginCodes.mayHold(text),
                    Runner.isKeptHome(new Runner.Round(Job.NOTIFICATIONS, model, prompt, false, true, 5), text));
            assertEquals(item.id(), LoginCodes.mayHold(text),
                    Runner.isKeptHome(new Runner.Round(Job.NOTIFICATIONS, model, prompt, true, true, 5), text));
        }
    }

    /** Other phones must get a sentence that can be read, and not a crash. */
    @Test
    public void aPhoneWithoutGooglesAiGetsAClearMessage() {
        Models.Model model = material.models().get(0);
        Ai.AiException why = assertThrows(Ai.AiException.class, () -> new Nano(model).prepare(words -> { }));
        assertFalse(why.getMessage().isBlank());
    }

    /** A file of a few gigabytes can get damaged. That must not take the bench down. */
    @Test
    public void aDamagedModelGivesAMessage() throws Exception {
        Models.Model model = material.models().stream().filter(each -> each.kind() == Models.Kind.OPEN).findFirst().orElseThrow();
        File broken = new File(app.getCacheDir(), "broken.litertlm");
        Files.write(broken.toPath(), new byte[100_000]);
        OpenModel open = new OpenModel(app, model);
        assertThrows(Ai.AiException.class, () -> open.load(broken));
        open.close();
        assertTrue(broken.delete());
    }

    @Test
    public void theHashOfAFileIsRight() throws Exception {
        File file = new File(app.getCacheDir(), "abc");
        Files.write(file.toPath(), "abc".getBytes(StandardCharsets.UTF_8));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", ModelFiles.hash(file));
        assertTrue(file.delete());
    }

    // ---- Downloads and models that the owner adds ---------------------------------------------

    private static final String ANSWER = "{'sha':'b706afd6d1b710ce4f40a76a2d3d1641612ed5d7','siblings':["
            + "{'rfilename':'README.md','size':5},"
            + "{'rfilename':'a_int4.litertlm','size':2700000000,'lfs':{'sha256':'" + "ab".repeat(32) + "','size':2700000000}},"
            + "{'rfilename':'b.litertlm','size':9,'lfs':{'sha256':'" + "cd".repeat(32) + "','size':900000000}}]}";

    @Test
    public void aModelThatWasLookedUpIsKeptAndCanGo() throws Exception {
        Finder.Link all = Finder.read("https://huggingface.co/maker/model");
        assertEquals(2, Finder.models(all, ANSWER).size());
        List<Models.Model> one = Finder.models(Finder.read("https://huggingface.co/maker/model/blob/main/a_int4.litertlm"), ANSWER);
        Models.Model model = one.get(0);
        assertEquals("maker/model/resolve/b706afd6d1b710ce4f40a76a2d3d1641612ed5d7/a_int4.litertlm", model.name());
        assertEquals("a_int4 (2.7 GB)", model.title());
        int before = material.models().size();
        assertTrue(material.addOwnModel(model));
        assertFalse("twice", material.addOwnModel(model));
        assertEquals(before + 1, material.models().size());
        assertTrue(new Material(app).models().contains(model));
        material.removeOwnModel(model);
        assertEquals(before, material.models().size());
    }

    @Test
    public void anOddAnswerIsRefused() {
        Finder.Link link = Finder.read("https://huggingface.co/maker/model");
        for (String odd : new String[] {"", "<html>", "{}", ANSWER.replace("b706", "zzzz"), ANSWER.replace(".litertlm", ".bin")}) {
            Exception why = assertThrows(odd, Exception.class, () -> Finder.models(link, odd));
            assertFalse("would crash: " + why, why instanceof RuntimeException);
        }
    }

    /** A file name is a stranger's text too. It must not be able to write lines of its own in the list. */
    @Test
    public void oneOddFileIsLeftOutAndTheOtherStays() throws Exception {
        Finder.Link link = Finder.read("https://huggingface.co/maker/model");
        for (String odd : new String[] {ANSWER.replace("ab".repeat(32), "x"), ANSWER.replace("a_int4", "a|b"),
                ANSWER.replace("a_int4", "../a"), ANSWER.replace("a_int4", "a | claude | m\\nz"),
                ANSWER.replace("a_int4", "a | nano | fast\\nb | c | nano | d"), ANSWER.replace("'size':2700000000}", "'size':-1}")}) {
            List<Models.Model> found = Finder.models(link, odd);
            assertEquals(odd, 1, found.size());
            assertEquals("b (0.9 GB)", found.get(0).title());
        }
    }

    @Test
    public void aModelThatIsReadyIsNotFetchedAgain() throws Exception {
        Models.Model tiny = Models.read("own-x | Tiny | open | maker/m/resolve/x/a.litertlm | 3 | " + "ef".repeat(32)).get(0);
        Files.write(new ModelFiles(app).file(tiny).toPath(), new byte[3]);
        Downloads downloads = new Downloads(app);
        downloads.start(tiny, true);
        assertFalse(downloads.isWanted(tiny));
        assertEquals(Downloads.State.READY, downloads.state(tiny));
        downloads.delete(tiny);
        assertEquals(Downloads.State.NONE, downloads.state(tiny));
    }

    /** Whether the virtual phone has internet does not matter: Android must take the job, and Pause must end it. */
    @Test
    public void aDownloadCanBeStartedAndPaused() {
        Models.Model model = openModels().get(0);
        Downloads downloads = new Downloads(app);
        android.app.job.JobScheduler jobs = app.getSystemService(android.app.job.JobScheduler.class);
        assertEquals(Downloads.State.NONE, downloads.state(model));
        try (ActivityScenario<DownloadsActivity> scenario = ActivityScenario.launch(new Intent(app, DownloadsActivity.class))) {
            scenario.onActivity(open -> downloads.start(model, false));
            assertTrue(downloads.log(model), downloads.isWanted(model));
            assertTrue("Android has no such job", jobs.getPendingJob(Downloads.jobId(model)) != null);
            assertTrue(List.of(Downloads.State.WAITING, Downloads.State.RUNNING).contains(downloads.state(model)));
            scenario.onActivity(open -> downloads.pause(model));
            assertFalse(downloads.isWanted(model));
            assertNull(jobs.getPendingJob(Downloads.jobId(model)));
        }
        assertTrue(downloads.log(model), downloads.log(model).contains("Paused by you."));
    }

    @Test
    public void aLostDownloadSaysSo() {
        Models.Model model = openModels().get(0);
        Downloads downloads = new Downloads(app);
        app.getSharedPreferences("downloads", Context.MODE_PRIVATE).edit().putBoolean(model.sha256() + ".wanted", true).commit();
        downloads.noticeLost(model);
        assertEquals(Downloads.State.FAILED, downloads.state(model));
        assertTrue(downloads.why(model).contains("Start carries on"));
    }

    @Test
    public void anOpenModelThatIsNotThereGivesAResultThatSaysWhereToGo() throws Exception {
        Prompts prompts = material.prompts();
        new Runner(app, words -> { }).run(List.of(new Runner.Round(Job.EMAILS, openModels().get(0),
                prompts.of(Job.EMAILS).get(0), false, false, 5)), prompts);
        assertTrue(material.results(true), material.results(true).contains("Start it on the page Downloads."));
    }
}
