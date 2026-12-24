package dev.steady.keys.core;

import java.util.Locale;

/**
 * The first item is committed by holding and releasing without sliding. That is the umlaut or ß on
 * the keys that have one, and the digit on the rest of the top row.
 */
public final class Variants {
    private Variants() {}
    private static final String[] DIGITS = {"1","2","3","4","5","6","7","8","9","0"};

    public static String digit(String key) {
        int col = "qwertzuiop".indexOf(key);
        return col < 0 || key.length()!=1 ? "" : DIGITS[col];
    }

    /** What the corner of a letter key promises: what a hold commits, then the digit if that is another one. */
    public static String hint(String key, boolean upper) {
        String umlaut = "aous".contains(key) ? forKey(key, upper, false).substring(0, 1) : "";
        return umlaut + digit(key);
    }

    public static String forKey(String key, boolean upper) { return forKey(key, upper, upper); }

    /** No word starts with ß, so only capitals throughout ask for ẞ. */
    public static String forKey(String key, boolean upper, boolean all) {
        String extras = switch (key) {
            case "q" -> "θ";
            case "w" -> "ωŵ";
            case "e" -> "éèêëēėęε∈";
            case "r" -> "®ρř√";
            case "t" -> "™τ†";
            case "y" -> "ýÿŷ¥";
            case "u" -> "üúùûūůμ∪";
            case "i" -> "íìîïīį∞∫";
            case "o" -> "öóòôõøœō°";
            case "p" -> "πφ¶∏";
            case "a" -> "äáàâãåæāα∀";
            case "s" -> "ßśšşσ∑§";
            case "d" -> "δΔðđď∂°";
            case "f" -> "ƒφ";
            case "g" -> "γğ";
            case "h" -> "ηħ";
            case "j" -> "ĵ";
            case "k" -> "κ≤≥";
            case "l" -> "λłľ£";
            case "z" -> "žźżζ";
            case "x" -> "×÷χξ";
            case "c" -> "çćč©¢";
            case "v" -> "ν√∇";
            case "b" -> "β•";
            case "n" -> "ñńň∩";
            case "m" -> "μ±∓";
            case "." -> "…?!·°";
            case "," -> "—–'’“”";
            case "-" -> "—–−±";
            case "+" -> "±∓";
            case "=" -> "≠≈≡≤≥";
            case "<" -> "←≤≪";
            case ">" -> "→≥≫";
            case "/" -> "÷⁄\\";
            case "$" -> "€£¥¢₹";
            case "€" -> "$£¥¢₹";
            case "(" -> "[{<";
            case ")" -> "]}>";
            case "*" -> "×•";
            case "√" -> "✓";
            case "§" -> "¶©®™";
            case "%" -> "‰";
            case "!" -> "¡";
            case "?" -> "¿";
            case "'" -> "’‘′";
            case "\"" -> "“”″";
            case "0" -> "°⁰";
            case "1" -> "¹½⅓¼";
            case "2" -> "²⅔";
            case "3" -> "³¾";
            default -> "";
        };
        String first = "ou".contains(key) && !key.isEmpty() ? extras.substring(0, 1) : "";
        extras = first + digit(key) + extras.substring(first.length());
        if (!upper) return extras;
        extras = extras.replace("δΔ","Δ");
        if (all) return extras.replace('ß','ẞ').toUpperCase(Locale.ROOT);
        return extras.startsWith("ß") ? "ß" + extras.substring(1).toUpperCase(Locale.ROOT) : extras.toUpperCase(Locale.ROOT);
    }
}
