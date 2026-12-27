// Copyright 2026 Benjamin Sanchez and the OwnBridge contributors.
// SPDX-License-Identifier: Apache-2.0
package app.ownbridge;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * Tells whether words may hold a login code or a link that signs in, so that the Guardian does not
 * keep them. Plain rules, no AI. It is meant to be too careful: a parcel's pick-up code is left out
 * too, and that does no harm. It will still miss some, in languages it does not know or in a wording
 * nobody thought of. Plain Java.
 */
final class LoginCodes {
    /** Four to ten signs with at least one figure, or figures in groups or one by one. */
    private static final String CODE = "(?:[0-9]{2,4}(?: ?[ .\\-] ?[0-9]{2,4}){1,3}"
            + "|[0-9](?:[ .\\-][0-9]){3,7}"
            + "|(?=[a-z]{0,9}[0-9])[a-z0-9]{4,10})";
    private static final Pattern HAS_CODE =
            Pattern.compile("(?<![a-z0-9])(?:[a-z]{1,3}-)?" + CODE + "(?![a-z0-9])");
    /** Nothing but a code, as when the words around it came in another message. */
    private static final Pattern ONLY_CODE =
            Pattern.compile("[^a-z0-9]*(?:[a-z]{1,3}-)?(?:[0-9]{4,10}|[0-9]{2,4} ?[ .\\-] ?[0-9]{2,4})[^a-z0-9]*");
    private static final Pattern LINK = Pattern.compile("https?://|www\\.|[a-z0-9]\\.[a-z]{2,}/");

    /** The start or the whole of words for a code or for signing in, without accents. */
    private static final Pattern SIGN_IN = Pattern.compile("(?<![a-z])(?:"
            // English
            + "code|otp|2fa|mfa|m?tan(?![a-z])|pin(?![a-z])|pincode|passcode|passwor|password|verif|"
            + "authenti|one[ -]?time|log[ -]?in|log[ -]?on|sign[ -]?in|security|confirm|"
            // Dutch and German
            + "inlog|aanmeld|wachtwoord|eenmalig|bevestig|beveilig|toegang|anmeld|einmal|bestatig|"
            + "kennwort|passwort|sicherheit|zugang|"
            // Spanish, Portuguese, Italian and French
            + "codigo|clave|contrasen|senha|acesso|acceso|codice|parola|accesso|mot de passe|"
            + "connexion|connecter|identifi|usage unique|"
            // Polish, Turkish, Swedish, Danish, Norwegian, Finnish, Indonesian
            + "kod|has[lł]o|sifre|dogrulama|losen|adgang|kirjautu|sandi)"
            // Longer words that end in one: verificatiecode, Bestatigungscode, engangskode.
            + "|[a-z](?:code|kode|kod|koodi)(?![a-z])"
            // Russian, Ukrainian, Greek, Arabic, Hebrew, Hindi, Chinese, Japanese, Korean. Taken apart
            // in the same way as the words they are looked for in.
            + plain("|код|парол|κωδικ|رمز|كلمة|קוד|סיסמ|कोड|ओटीपी|验证|驗證|密码|密碼|认证|認証|コード|인증|비밀번호"));

    /**
     * A number that can be a code when only a word such as "enter" stands with it. Not a year, a date, a time,
     * money, points or steps, or far too much would be left out. So a code from 1900 to 2099 is missed here.
     */
    private static final String NUMBER = "(?<![a-z0-9]|[0-9][.,:/\\-]|[\u20AC$\u00A3]|[\u20AC$\u00A3] )(?:[a-z]{1,3}-)?"
            + "(?!(?:19|20)[0-9]{2}(?![0-9]))"
            + "(?:[0-9]{4,8}|[0-9]{3}[ \\-][0-9]{3,4}|[0-9]{4}[ \\-][0-9]{4}|[0-9]{2} [0-9]{2} [0-9]{2})"
            + "(?![a-z0-9%]|[.,:/\\-][0-9]"
            + "| ?(?:[\u20AC$\u00A3]|eur|dollar|pound|usd|gbp|point|punt|punkt|pont|step|stap|schritt|paso|pass[io]|pas |k?cal|km))";
    private static final Pattern HAS_NUMBER = Pattern.compile(NUMBER);
    /** "Enter 482913 to continue": told to type a number, with no word for a code. */
    private static final Pattern TYPE_IT = Pattern.compile("(?<![a-z])(?:(?:"
            + "enter|type|key in|"
            // Dutch and German
            + "voer|vul|typ|toets|gib|geben sie|tippe|tippen sie|"
            // Spanish, Portuguese, Italian and French
            + "ingresa|ingrese|introduce|introduzca|escribe|digite|digita|insira|introduza|inserisci|inserire|"
            + "immetti|saisis|saisissez|entrez|tapez|composez|"
            // Polish, Swedish, Danish, Norwegian, Finnish, Indonesian and Russian
            + "wpisz|ange|indtast|tast inn|syota|masukkan" + plain("|введите") + ")(?![a-z])[^0-9]{0,30}"
            // "Use" says it only right before the number.
            + "|(?:use|usa|usar|utiliza|utilise|utilisez|gebruik|verwende|verwenden sie)[ :]{1,3})" + NUMBER
            // Dutch and German can put the number first.
            + "|" + NUMBER + "[ \"']{1,3}(?:in te voeren|invoeren|intypen|eingeben|einzugeben|eintippen)");
    /** What is said about a code and hardly about another number. Only counts with such a number. */
    private static final Pattern KEEP_IT_SECRET = Pattern.compile("(?<![a-z])(?:"
            + "(?:do not|don.?t|never)(?: ever)? (?:share|disclose|reveal|forward|(?:give|tell) (?:it|this|[0-9]))|"
            // Dutch and German
            + "niet (?:delen|doorgeven)|nooit (?:delen|doorgeven)|deel [a-z0-9 ]{0,20}(?:niet|nooit|niemand)|"
            + "(?:nicht|niemals|nie) (?:weitergeben|teilen|weiter(?![a-z]))|teilen sie [a-z0-9 ]{0,20}(?:nicht|niemand|niemals)|"
            // Spanish, Portuguese, Italian and French
            + "(?:no|nunca|nao|non|mai) (?:l[aeo]s? |[ao] )?(?:compart|partilh|condivid)|"
            + "ne (?:l[ae]s? )?(?:pas |jamais )?(?:l[ae]s? )?(?:partage|communique|divulgue))");

    private LoginCodes() {
    }

    /**
     * True if these words may hold a code or a link that signs in, alone or together with the names
     * beside them. A name that is only figures is no code: it is mostly a phone number.
     */
    static boolean mayHold(String words, String... names) {
        String plain = plain(words);
        if (ONLY_CODE.matcher(plain).matches()) {
            return true;
        }
        StringBuilder all = new StringBuilder(plain).append('\n');
        for (String name : names) {
            all.append(plain(name)).append('\n');
        }
        return SIGN_IN.matcher(all).find() && (HAS_CODE.matcher(all).find() || LINK.matcher(all).find())
                || TYPE_IT.matcher(plain).find()
                || KEEP_IT_SECRET.matcher(all).find() && hasNumber(plain, names);
    }

    /** In the words, or in a name with too few figures for a phone number. */
    private static boolean hasNumber(String plain, String... names) {
        if (HAS_NUMBER.matcher(plain).find()) {
            return true;
        }
        for (String name : names) {
            String plainName = plain(name);
            if (plainName.chars().filter(each -> each >= '0' && each <= '9').count() <= 8
                    && HAS_NUMBER.matcher(plainName).find()) {
                return true;
            }
        }
        return false;
    }

    /** Small letters without accents, plain figures, dashes and spaces, and none of the signs that nobody can see. */
    private static String plain(String words) {
        StringBuilder plain = new StringBuilder();
        Normalizer.normalize(words, Normalizer.Form.NFKD).codePoints().forEach(each -> {
            int kind = Character.getType(each);
            if (kind == Character.DECIMAL_DIGIT_NUMBER) {
                plain.append(Character.digit(each, 10));
            } else if (kind == Character.DASH_PUNCTUATION || each == 0x2212) { // And the minus sign.
                plain.append('-');
            } else if (kind == Character.SPACE_SEPARATOR) {
                plain.append(' ');
            } else if (kind != Character.NON_SPACING_MARK && kind != Character.FORMAT) {
                plain.appendCodePoint(Character.toLowerCase(each));
            }
        });
        return plain.toString();
    }
}
