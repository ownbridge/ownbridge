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
    }

    @Test
    public void everyPageOpens() {
        for (Class<?> page : List.of(MainActivity.class, MarkActivity.class, KeyActivity.class, FilterActivity.class,
                RunActivity.class, ResultsActivity.class)) {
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
        Models.Model model = material.models().stream().filter(each -> each.kind() == Models.Kind.GEMMA).findFirst().orElseThrow();
        File broken = new File(app.getCacheDir(), "broken.litertlm");
        Files.write(broken.toPath(), new byte[100_000]);
        Gemma gemma = new Gemma(app, model);
        assertThrows(Ai.AiException.class, () -> gemma.load(broken));
        gemma.close();
        assertTrue(broken.delete());
    }

    @Test
    public void theHashOfAFileIsRight() throws Exception {
        File file = new File(app.getCacheDir(), "abc");
        Files.write(file.toPath(), "abc".getBytes(StandardCharsets.UTF_8));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Gemma.hash(file));
        assertTrue(file.delete());
    }
}
