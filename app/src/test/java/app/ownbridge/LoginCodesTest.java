// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class LoginCodesTest {
    @Test
    public void codesInManyLanguagesAreFound() {
        for (String words : new String[] {
                "Your verification code is 482913", "G-482913 is your Google verification code.",
                "Use 482 913 to log in", "482-913 is your one-time password", "PIN: 4821",
                "Your Steam code: Q7RTX", "Je verificatiecode is 482913",
                "Uw inlogcode: 48 29 13", "Eenmalig wachtwoord 482913", "Tu código es 482913",
                "Seu código de acesso: 482913", "Ihr Bestätigungscode lautet 482913",
                "Votre code de connexion : 482913", "Il tuo codice è 482913",
                "Twoje hasło jednorazowe: 482913", "Doğrulama kodu 482913", "Ваш код 482913",
                "رمز التحقق ٤٨٢٩١٣", "您的验证码是482913", "認証コード: 482913", "인증번호 482913",
                "आपका कोड 482913", "Your code is ４８２９１３", "Your code is 482\u2013913", "Your code is 482\u2011913",
                "Code: 482 - 913", "Your code: 4 8 2 9 1 3", "mTAN: 482913", "Code: 482\u00A0913",
                "Your c\u200Bode is 48\u200B2913"}) {
            assertTrue(words, LoginCodes.mayHold(words));
        }
    }

    /** One for each way of saying it, with no word for a code in any of them. */
    @Test
    public void aNumberToTypeIsFound() {
        for (String words : new String[] {"Enter 482913 to continue", "Enter:482913", "Enter (482913)", "Enter G-482913",
                "Enter 482-913 in the app", "Enter 4829 1358 now", "Enter 48 29 13", "Enter\n482913", "Please type 4829",
                "Key in 482913", "Use 482913 to continue", "Voer 482913 in om door te gaan", "Vul 482 913 in",
                "Typ 482913", "Toets 482913", "Gebruik 482913 om door te gaan", "482913 invoeren",
                "Gib 482913 ein", "Geben Sie 482913 ein", "Tippe 482913", "Tippen Sie 482913", "Verwenden Sie 482913",
                "482913 eingeben", "Ingresa 482913 para continuar", "Ingrese 482913", "Introduce 482913",
                "Introduzca 482913", "Escribe 482913", "Usa 482913 para continuar", "Digite 482913 para continuar",
                "Insira 482913", "Introduza 482913", "Inserisci 482913 per continuare", "Digita 482913",
                "Immetti 482913", "Inserire 482913", "Saisis 482913", "Saisissez 482913 pour continuer",
                "Entrez 482913", "Tapez 482913", "Composez 482913", "Utilisez 482913", "Wpisz 482913", "Ange 482913",
                "Indtast 482913", "Tast inn 482913", "Syötä 482913", "Masukkan 482913", "Введите 482913"}) {
            assertTrue(words, LoginCodes.mayHold(words));
        }
    }

    @Test
    public void aNumberToKeepSecretIsFound() {
        for (String words : new String[] {"Do not share this with anyone", "Do not share", "don\u2019t share it",
                "Never share this", "Do not ever share this", "Do not disclose it", "Never reveal it", "Do not forward this",
                "Never give it to anyone", "Do not tell this to anyone", "Niet delen", "Niet doorgeven", "Nooit delen",
                "Deel dit niet", "Deel dit nooit", "Deel dit met niemand", "Nicht weitergeben", "Nicht teilen",
                "Geben Sie dies nicht weiter", "Teilen Sie dies nicht", "No lo compartas", "Nunca lo compartas",
                "Não compartilhe", "Nunca compartilhe", "Não o partilhe", "Non condividerlo", "Non lo condividere",
                "Ne le partagez pas", "Ne partagez pas", "Ne pas partager", "Ne jamais partager", "Ne pas communiquer"}) {
            assertTrue(words, LoginCodes.mayHold("482913. " + words));
            assertTrue(words, LoginCodes.mayHold(words + ":482913"));
            assertTrue("the number in the title: " + words, LoginCodes.mayHold(words, "482913"));
            assertFalse("no number: " + words, LoginCodes.mayHold(words));
            assertFalse("from a phone number: " + words, LoginCodes.mayHold(words, "+31 6 1234 5678"));
        }
        assertTrue(LoginCodes.mayHold("482913", "Do not share this"));
        assertTrue(LoginCodes.mayHold("Never give 482913 to anyone"));
        assertTrue(LoginCodes.mayHold("Deel 482913 nooit"));
    }

    /** All with a word or a number that comes close. */
    @Test
    public void otherNumbersAreKept() {
        for (String words : new String[] {"Enter now and win 2026 prizes", "Enter to win \u20AC5,000", "Enter to win \u20AC5000",
                "Enter to win \u20AC 5000", "Enter to win 5000 euros", "Enter to win $5000", "Enter to win 5000%",
                "Enter before 31-12-2026", "Enter from 12:30:4500", "Type 12 is out", "Enter the 2027 marathon",
                "Centre 482913 is open", "Reuse 482913 bags", "Enter flight KL4829", "Enter hall 4829b",
                "Introduce a friend and get 5000 points", "Vul je tank, 1500 punten cadeau",
                "Vul je tank voor 1.899 per liter", "Never give up! You walked 10000 steps", "Gib mir die 5000 Euro morgen",
                "What type of car is it? 4500 euro", "Do not share your seat", "Your order 482913 is on its way",
                "Enter the hall at the far end of the long corridor, then ask for room 4829",
                "Take 40% off your next three rides", "Call 0612345678 about the car", "Use the lift to floor 4829"}) {
            assertFalse(words, LoginCodes.mayHold(words));
        }
    }

    @Test
    public void aCodeInAPartOfItsOwnIsFound() {
        assertTrue(LoginCodes.mayHold("482913", "Bank"));
        assertTrue(LoginCodes.mayHold("* 482-913 *", "Bank"));
        assertTrue(LoginCodes.mayHold("It is 482913, do not share it", "Your login code"));
        assertTrue(LoginCodes.mayHold("", "482913 is your code"));
    }

    @Test
    public void aPhoneNumberAsANameIsNoCode() {
        assertFalse(LoginCodes.mayHold("Dinner at 19:30?", "0612345678", "0612345678"));
    }

    @Test
    public void linksThatSignInAreFound() {
        assertTrue(LoginCodes.mayHold("Sign in to Example: https://example.com/abcdef"));
        assertTrue(LoginCodes.mayHold("Confirm your address at example.com/abcdef"));
    }

    @Test
    public void ordinaryWordsAreKept() {
        for (String words : new String[] {"Dinner at 19:30?", "Call me on the way home",
                "Your parcel arrives today", "See you 24 December", "Look at https://example.com/cat",
                "I forgot my password again", "", "😀😀😀"}) {
            assertFalse(words, LoginCodes.mayHold(words));
        }
    }

    /** A stranger chooses the words, so no words may keep the Guardian busy. */
    @Test(timeout = 20_000)
    public void noWordsTakeLong() {
        for (String piece : new String[] {"a", "1", "-", "1 ", "12-", "code", "a1", "\u0301", "x.", ".a/", "enter ", "enter 1",
                "deel ", "deel a", "teilen sie ", "482913 ", "never ", "ne pas ", "a-", "use ", "use:", "\u20AC "}) {
            String many = piece.repeat(200_000 / piece.length());
            long start = System.nanoTime();
            LoginCodes.mayHold(many, many + "code", "code" + many + "!");
            long tookMs = (System.nanoTime() - start) / 1_000_000;
            assertTrue(piece + " took " + tookMs + " ms", tookMs < 3000);
        }
    }
}
