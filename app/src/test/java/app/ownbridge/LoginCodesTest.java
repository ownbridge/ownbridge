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
    @Test(timeout = 5000)
    public void noWordsTakeLong() {
        for (String piece : new String[] {"a", "1", "-", "1 ", "12-", "code", "a1", "\u0301", "x.", ".a/"}) {
            StringBuilder many = new StringBuilder();
            while (many.length() < 20_000) {
                many.append(piece);
            }
            LoginCodes.mayHold(many.toString(), many + "code", "code" + many + "!");
        }
    }
}
