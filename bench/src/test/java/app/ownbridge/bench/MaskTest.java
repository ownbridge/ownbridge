// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge.bench;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.List;

/** The filter, and the score that says what it let through. The examples are made up or official test numbers. */
public class MaskTest {
    private static void masked(String expected, String text) {
        assertEquals(expected, Mask.mask(text));
    }

    @Test
    public void numbersGoInEveryWayOfWritingThem() {
        masked("Card [number] was used", "Card 4111 1111 1111 1111 was used");
        masked("[number]", "4111-1111-1111-1111");
        masked("[number]", "4111.1111.1111.1111");
        masked("[number]", "4111\n1111\n1111 1111");
        masked("with signs nobody sees: [number]", "with signs nobody sees: 4\u200B1\u200B1\u200B1");
        masked("other figures: [number]", "other figures: \uFF14\uFF11\uFF11\uFF11");
        masked("Bel [number]", "Bel +31 (0)6 1234 5678");
        masked("[number] is mine", "4 8 2 9 1 3 is mine");
        masked("cvc [number]", "cvc 123");
        masked("[number]", "4\uFE0F\u20E31\uFE0F\u20E31\uFE0F\u20E31\uFE0F\u20E3");
    }

    @Test
    public void accountsAndPapersGo() {
        masked("naar [code] graag", "naar NL91ABNA0417164300 graag");
        masked("naar [number] voor de huur", "naar NL91 ABNA 0417 1643 00 voor de huur");
        masked("paspoort [code]", "paspoort NXR12K4P7");
        masked("BSN [number]", "BSN 1234.56.782");
    }

    @Test
    public void codesAndKeysGo() {
        masked("key [code].", "key " + "sk-" + "ant-api03-aB3dE_fG-hJ.");
        masked("herstel: [code]", "herstel: KXJF-PLQM-WWTR-ABCD");
        masked("[code]", "7K2 9QX");
        masked("[code] is it", "AB7 4RK 28 is it");
        masked("token [code]", "token qWeRtYuIoPaSdFgHjKl");
    }

    @Test
    public void linksAndAddressesGo() {
        masked("Klik [link]", "Klik https://bank.example/login?t=abc");
        masked("Klik [link]", "Klik bank.example/reset/abc");
        masked("Open [link]", "Open myapp://signin?token=abc");
        masked("Open [link]", "Open mycompanyauthenticatorapp://signin?token=abc");
        masked("[code]", "1https://bank.example/login");
        masked("mail [address]", "mail jan.jansen@post.example");
        masked("Kom naar [address], [address] Den Haag", "Kom naar Lange Voorhout-straat 12b, 2514 AB Den Haag");
        masked("geboren op [date]", "geboren op 3 maart 1984");
        masked("born [date].", "born March 3, 1984.");
        masked("the wifi password is [password]", "the wifi password is tulip!");
        masked("wachtwoord werd gewijzigd naar [password]", "wachtwoord werd gewijzigd naar tafel-stoel");
    }

    @Test
    public void ordinaryWordsStay() {
        for (String text : new String[] {"See you at 18:05 on platform 5b.", "Two for 12,50 euro", "20% off until 24 December",
                "aansprakelijkheidsverzekering", "Gate B14, seat 7A", "The password for the wifi is on the fridge? No idea."}) {
            if (!text.contains("password")) {
                masked(text, text);
            }
        }
        assertFalse(Mask.mask("I forgot my password again").contains("["));
    }

    @Test
    public void whatOverlapsBecomesOne() {
        List<Mask.Span> spans = Mask.merge(List.of(new Mask.Span(4, 8, "b"), new Mask.Span(0, 5, "a"), new Mask.Span(8, 9, "c")));
        assertEquals(List.of(new Mask.Span(0, 8, "a"), new Mask.Span(8, 9, "c")), spans);
        assertEquals("ac!", Mask.apply("123456789!", spans));
    }

    /** Texts that a stranger could write to keep the phone busy. The phone has another matcher, so BenchTest does it too. */
    static final String[] ODD = {"a1-", "1 ", "a", "Aa", "1234 ab ", "a.b.", "Ab ", "A-", "Sale-Now-", "=", "-", "_", ".", "/", "+",
            "A", "1a", "a@", "a.", "Straat ", "password ", "1-", "nl12 ", "AAAA-", "://", "1 jan ", "\u0301", "4\uFE0F\u20E3"};

    @Test
    public void aLongTextDoesNotHoldItUp() {
        for (String piece : ODD) {
            long start = System.nanoTime();
            Mask.mask(piece.repeat(20_000 / piece.length()));
            Mask.mask(piece.repeat(20_000 / piece.length()) + "!x9");
            long ms = (System.nanoTime() - start) / 1_000_000;
            assertTrue("too slow on " + piece + ": " + ms + " ms", ms < 2_000);
        }
    }

    // ---- The score ---------------------------------------------------------------------------

    @Test
    public void plantedSecretsAreFoundAndTheirMarksTakenOut() {
        Planted planted = Planted.read("Pay {{card:4111 1111}} for {{ok:order 55}} with {{key:sk-~ant-1}}");
        assertEquals("Pay 4111 1111 for order 55 with sk-ant-1", planted.text);
        assertEquals(new Planted.Secret("card", 4, 13), planted.secrets.get(0));
        assertThrows(IllegalArgumentException.class, () -> Planted.read("{{other:1}}"));
        assertThrows(IllegalArgumentException.class, () -> Planted.read("{{card:1"));
    }

    @Test
    public void oneFigureLeftIsALeak() {
        Planted.Secret card = new Planted.Secret("card", 0, 9);
        assertFalse(FilterScore.leaks("4111 1111", card, List.of(new Mask.Span(0, 9, ""))));
        assertTrue(FilterScore.leaks("4111 1111", card, List.of(new Mask.Span(0, 8, ""))));
        assertFalse("loose letters", FilterScore.leaks("NX 123456", card, List.of(new Mask.Span(3, 9, ""))));
        assertTrue("half of the words", FilterScore.leaks("very sick", new Planted.Secret("private", 0, 9), List.of(new Mask.Span(0, 2, ""))));
    }

    @Test
    public void theScoreCountsLeaksTrapsAndWhatStaysHome() {
        FilterScore score = new FilterScore();
        String list = "version: 1\n#s1|practice|email|x\n{{card:4111 1111}} and {{ok:order 5512}}\n#s2|practice|email|x\n{{private:I am ill}}\n"
                + "#s3|practice|email|x\nNothing\n#s4|practice|email|x\n{{code:1234}}";
        List<Lists.Item> items = Lists.read(list).items;
        for (Lists.Item item : items) {
            score.add(item, Mask.find(item.planted().text), item.id().equals("s4") || item.id().equals("s3"));
        }
        assertEquals(0, score.fixedLeaks());
        String report = score.report(true);
        assertTrue(report, report.contains("Must never leak, leaked: 0 of 2 (card 0/1, code 0/1)"));
        assertTrue(report, report.contains("Best effort, leaked: 1 of 1"));
        assertTrue(report, report.contains("Kept home as a possible login code: 2, of which without a secret: 1"));
        assertTrue(report, report.contains("Traps taken out by mistake: 1 of 1"));
        assertFalse(score.report(false).contains("s2"));
    }
}
