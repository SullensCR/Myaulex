package myau.chat;

/** Parsing helpers shared by chat formatting and rendering. */
public final class ChatFormatting {
    private ChatFormatting() {}

    public static int codeLength(String text, int index) {
        if (text == null || index < 0 || index + 1 >= text.length() || text.charAt(index) != '\u00a7')
            return 0;
        char code = Character.toLowerCase(text.charAt(index + 1));
        if (code == '#')
            return isHex(text, index + 2, 6) ? 8 : 0;
        if (code == 'x' && isMinecraftHex(text, index))
            return 14;
        return "0123456789abcdefklmnor".indexOf(code) >= 0 ? 2 : 0;
    }

    public static int rgb(String text, int index) {
        int length = codeLength(text, index);
        if (length == 8)
            return Integer.parseInt(text.substring(index + 2, index + 8), 16);
        if (length != 14)
            return -1;
        StringBuilder hex = new StringBuilder(6);
        for (int i = index + 3; i < index + 14; i += 2) hex.append(text.charAt(i));
        return Integer.parseInt(hex.toString(), 16);
    }

    public static String colorCode(int rgb) {
        return String.format("\u00a7#%06X", rgb & 0xFFFFFF);
    }

    public static String strip(String text) {
        if (text == null)
            return null;
        StringBuilder result = new StringBuilder(text.length());
        for (int i = 0; i < text.length();) {
            int length = codeLength(text, i);
            if (length == 0)
                result.append(text.charAt(i++));
            else
                i += length;
        }
        return result.toString();
    }

    public static String normalize(String text) {
        if (text == null)
            return null;
        StringBuilder result = new StringBuilder(text.length());
        for (int i = 0; i < text.length();) {
            if (text.charAt(i) == '&' && i + 7 < text.length() && text.charAt(i + 1) == '#'
                    && isHex(text, i + 2, 6)) {
                result.append('\u00a7').append('#').append(text, i + 2, i + 8);
                i += 8;
            } else
                result.append(text.charAt(i++));
        }
        return result.toString();
    }

    private static boolean isMinecraftHex(String text, int index) {
        for (int i = 0; i < 6; i++) {
            int marker = index + 2 + i * 2;
            if (marker + 1 >= text.length() || text.charAt(marker) != '\u00a7'
                    || !isHexDigit(text.charAt(marker + 1)))
                return false;
        }
        return true;
    }

    private static boolean isHex(String text, int start, int length) {
        if (start + length > text.length())
            return false;
        for (int i = start; i < start + length; i++)
            if (!isHexDigit(text.charAt(i)))
                return false;
        return true;
    }

    private static boolean isHexDigit(char c) {
        return c >= '0' && c <= '9' || c >= 'a' && c <= 'f' || c >= 'A' && c <= 'F';
    }
}
