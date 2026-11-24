package myau.accounts;

import java.security.SecureRandom;

/** Offline Minecraft names: 3–16 ASCII letters, digits or underscores (vanilla limits). */
public final class OfflineNames {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final char[] ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789_".toCharArray();

    private OfflineNames() {}

    public static boolean valid(String name) {
        if (name == null || name.length() < 3 || name.length() > 16) return false;
        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (!(c >= 'a' && c <= 'z') && !(c >= 'A' && c <= 'Z') && !(c >= '0' && c <= '9') && c != '_') return false;
        }
        return true;
    }

    /** {@code RandomCharacters} generator shown by the design: a letter, then 11 mixed characters. */
    public static String random() {
        StringBuilder builder = new StringBuilder(12);
        builder.append((char) ('a' + RANDOM.nextInt(26)));
        for (int i = 1; i < 12; i++) builder.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
        return builder.toString();
    }
}
