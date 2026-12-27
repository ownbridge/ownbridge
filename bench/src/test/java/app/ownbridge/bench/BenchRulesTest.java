// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import app.ownbridge.bench.Score.Mark;

/** The plain parts of the bench: lists, prompts, answers and scores. The filter has a test of its own. */
public class BenchRulesTest {
    private static String asset(String name) throws IOException {
        return new String(Files.readAllBytes(Path.of("src/main/assets", name)), StandardCharsets.UTF_8);
    }

    private static Lists list(Job job) throws IOException {
        return Lists.read(asset("lists/" + job.file + ".txt"));
    }

    // ---- What comes with the bench -----------------------------------------------------------

    @Test
    public void theListsAreWhole() throws IOException {
        int[][] sizes = {{40, 80}, {100, 60}, {100, 60}, {80, 80}, {40, 80}};
        for (Job job : Job.values()) {
            Lists list = list(job);
            assertEquals(job.file, sizes[job.ordinal()][0], list.part(false, 999).size());
            assertEquals(job.file, sizes[job.ordinal()][1], list.part(true, 999).size());
        }
    }

    @Test
    public void everyAnswerInTheListsIsOneThatCanBeGiven() throws IOException {
        check(Job.NOTIFICATIONS, "action", Score.ACTIONS_NOTIFICATION);
        check(Job.EMAILS, "type", Score.TYPES);
        check(Job.EMAILS, "action", Score.ACTIONS_EMAIL);
        check(Job.QUESTIONS, "size", Score.SIZES);
        check(Job.QUESTIONS, "tool", Score.TOOLS);
        for (Lists.Item item : list(Job.EMAILS).items) {
            assertTrue(item.id(), !item.labels().isEmpty() && item.labels().size() <= 3
                    && Reading.FOLDERS.containsAll(item.labels()));
        }
        for (Lists.Item item : list(Job.FILES).items) {
            String folder = item.answers().get("folder");
            assertTrue(item.id(), folder.startsWith("new:") || Reading.FOLDERS.contains(folder));
        }
    }

    private static void check(Job job, String field, List<String> choices) throws IOException {
        for (Lists.Item item : list(job).items) {
            assertTrue(item.id() + " " + field, item.answers().containsKey(field)
                    && choices.containsAll(List.of(item.answers().get(field).split("/"))));
        }
    }

    @Test
    public void thePromptsAndModelsThatComeWithItCanBeRead() throws IOException {
        Prompts prompts = Prompts.read(asset("prompts.txt"));
        for (Job job : Job.values()) {
            assertFalse(prompts.of(job).isEmpty());
        }
        List<Models.Model> models = Models.read(asset("models.txt"));
        assertEquals(3, models.stream().filter(model -> !model.isOnPhone()).count());
        assertTrue(models.stream().filter(model -> model.kind() == Models.Kind.GEMMA)
                .allMatch(model -> model.bytes() > 2_000_000_000L));
    }

    // ---- Files that came from outside --------------------------------------------------------

    @Test
    public void damagedPromptsAreRefused() throws IOException {
        String good = asset("prompts.txt");
        for (String bad : new String[] {"", "404: Not Found", good.replace("version: ", "version: x"),
                good.replace("thinking: no", "thinking: maybe"), good.replace("temperature: 0", "temperature: 9"),
                good.replace("== emails", "== mails"), good.replace("== note", "== other"),
                good + "\n== emails A\n\nTwice", good + "\n== emails C\nmodel: other\n\nText", good + " ".repeat(200_001)}) {
            assertThrows(IllegalArgumentException.class, () -> Prompts.read(bad));
        }
    }

    @Test
    public void anItemKeepsItsAnswersAndItsPart() {
        Lists list = Lists.read("version: 4\n#e001|final|type=info|action=nothing/calendar|labels=Money,Home|a topic\nHello\nyou\n");
        Lists.Item item = list.items.get(0);
        assertEquals("4", list.version);
        assertTrue(item.isFinal());
        assertTrue(item.isRight("action", "calendar"));
        assertFalse(item.isRight("action", "pay"));
        assertFalse(item.isRight("nothing here", "?"));
        assertEquals(Set.of("Money", "Home"), item.labels());
        assertEquals("Hello\nyou", item.planted().text);
        assertThrows(IllegalArgumentException.class, () -> Lists.read("version: 1\n#a|final|t\nx\n#a|final|t\ny"));
        assertThrows(IllegalArgumentException.class, () -> Lists.read("version: 1\n#a|maybe|t\nx"));
    }

    // ---- Answers -----------------------------------------------------------------------------

    @Test
    public void onlyOneClearChoiceCounts() {
        List<String> verdicts = List.of("show", "silent");
        assertEquals("silent", Reading.choice("SHOW: silent\nDO: nothing", "SHOW", verdicts));
        assertEquals("silent", Reading.choice("**SHOW:** Silent.", "SHOW", verdicts));
        assertEquals("the last one", "show", Reading.choice("SHOW: silent\nNo, wait.\nSHOW: show", "SHOW", verdicts));
        assertEquals("copied the options", "?", Reading.choice("SHOW: show or silent", "SHOW", verdicts));
        assertEquals("?", Reading.choice("", "SHOW", verdicts));
        assertEquals("?", Reading.choice("It is silent.", "SHOW", verdicts));
        assertEquals("not_sure", Reading.choice("TOOL: not sure", "TOOL", Score.TOOLS));
        assertEquals("find_file", Reading.choice("TOOL: find_file", "TOOL", Score.TOOLS));
        assertEquals("needs_you", Reading.choice("TYPE: Needs you", "TYPE", Score.TYPES));
    }

    @Test
    public void labelsAreKnownOnesAndAtMostThree() {
        assertEquals(Set.of("Money", "Health"), Reading.labels("LABELS: money, Health, Dentist"));
        assertEquals(3, Reading.labels("LABELS: Money, Home, Health, Family, Work").size());
        assertEquals(Set.of("Not sure"), Reading.labels("LABELS: Not sure"));
        assertTrue(Reading.labels("nothing").isEmpty());
    }

    @Test
    public void placesOfFilesAreReadByNumber() {
        Map<Integer, String> places = Reading.places("Here you are:\n1: money\n2. New folder: Boat <b>\n- 3: Not sure\n99: Home", 3);
        assertEquals(Map.of(1, "Money", 2, "Boat b", 3, "Not sure"), places);
        assertEquals(Map.of(1, "Boat", 2, "Boat"), Reading.places("1: Boat\n2: boat", 2));
    }

    @Test
    public void privateWordsAreFoundInTheRealText() {
        String text = "Call 0612345678 about the depression. Depression again.";
        List<Mask.Span> spans = Reading.privateWords("PRIVATE: Call [number] about the depression\nPRIVATE: none", text);
        assertEquals("[private] 0612345678 [private]. Depression again.", Mask.apply(text, spans));
        assertTrue(Reading.privateWords("PRIVATE: none", text).isEmpty());
        assertTrue(Reading.privateWords("PRIVATE: words that are not there", text).isEmpty());
        assertEquals("both", 2, Reading.privateWords("PRIVATE: \"depression\"", text).size());
    }

    // ---- Scores ------------------------------------------------------------------------------

    private static Lists.Item item(String header, String text) {
        return Lists.read("version: 1\n#" + header + "\n" + text).items.get(0);
    }

    @Test
    public void aMissedMustSeeIsToldToTheOwnerAndNotCopied() {
        List<Score.Said> said = List.of(
                new Score.Said(item("n001|final|action=open|x", "Gas leak"), "SHOW: silent\nDO: open", false),
                new Score.Said(item("n002|final|action=nothing|x", "Sale"), "SHOW: silent\nDO: nothing", false),
                new Score.Said(item("n003|final|action=nothing|x", "Parcel"), null, false),
                new Score.Said(item("n004|final|action=open|x", "A code"), null, true));
        Map<String, Mark> marks = Map.of("n001", Mark.MUST_SEE, "n002", Mark.SILENT, "n003", Mark.NICE_TO_SEE, "n004", Mark.MUST_SEE);
        Score.Report report = Score.of(Job.NOTIFICATIONS, said, marks, false);
        assertTrue("one of four failed", report.toShare().contains(Score.WARNING));
        assertTrue(report.toShare(), report.toShare().contains("Show or silent right: 3 of 4"));
        assertTrue(report.toShare(), report.toShare().contains("Must see, shown: 1 of 2"));
        assertTrue(report.toShare(), report.toShare().contains("kept home: 1, without a usable answer: 1"));
        assertFalse("the final part names no items", report.toShare().contains("n001") || report.toShare().contains("Gas"));
        assertEquals("Gas leak", report.onlyForOwner());
        assertTrue(Score.of(Job.NOTIFICATIONS, said, marks, true).toShare().contains("n001 show must_see>silent"));
    }

    @Test
    public void emailsAreScoredOnLabelsBothWays() {
        List<Score.Said> said = List.of(new Score.Said(
                item("e1|practice|type=needs_you|action=pay|labels=Health,Money|x", "Bill"),
                "TYPE: needs_you\nDO: reply\nLABELS: Health, Home", false));
        String report = Score.of(Job.EMAILS, said, Map.of(), true).toShare();
        assertTrue(report, report.contains("Triage right: 1 of 1"));
        assertTrue(report, report.contains("Action right: 0 of 1"));
        assertTrue(report, report.contains("Labels found: 1 of 2"));
        assertTrue(report, report.contains("Labels given that belong: 1 of 2"));
    }

    @Test
    public void aFolderFitsAGroupOnlyIfItHoldsMostOfIt() {
        StringBuilder list = new StringBuilder("version: 1");
        for (int i = 1; i <= 6; i++) {
            list.append("\n#f").append(i).append("|practice|folder=new:boat|x\nboat ").append(i).append(".pdf");
        }
        list.append("\n#f7|practice|folder=Money|x\ntax.pdf");
        List<Lists.Item> files = Lists.read(list.toString()).items;
        String good = Folders.report(files, Map.of(1, "Sail", 2, "Sail", 3, "Sail", 4, "Sail", 5, "Home", 6, "Home", 7, "Money"), true);
        assertTrue(good, good.contains("Right place: 5 of 7\nGroups found: 1 of 1\nFolders for nothing: 0"));
        String half = Folders.report(files, Map.of(1, "Sail", 2, "Sail", 3, "Sail", 7, "Tax"), true);
        assertTrue(half, half.contains("Right place: 0 of 7\nGroups found: 0 of 1\nFolders for nothing: 2\nFiles without an answer: 3"));
        List<String> names = files.stream().map(file -> file.planted().text).toList();
        String code = Folders.report(files, Folders.byWord(names), true);
        assertTrue(code, code.contains("Groups found: 1 of 1"));
    }

    @Test
    public void quotedMailIsCutOff() {
        assertEquals("Thanks!", QuotedMail.cut("Thanks!\n\nOn Mon, 14 Dec 2026, Ann wrote:\n> old"));
        assertEquals("Dank je", QuotedMail.cut("Dank je\n-----Oorspronkelijk bericht-----\nold"));
        assertEquals("> all of it", QuotedMail.cut("> all of it"));
    }
}
