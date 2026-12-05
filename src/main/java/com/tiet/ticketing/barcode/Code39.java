package com.tiet.ticketing.barcode;

import java.util.Locale;
import java.util.Map;

/**
 * Code 39 (ISO/IEC 16388) barcode encoder producing a vector SVG path.
 * <p>
 * Every character is nine elements, alternating bar and space and starting with a bar, of which
 * exactly three are wide. Characters are separated by one narrow space, the message is framed by
 * the {@code *} start/stop character, and a quiet zone of ten narrow widths sits on each side.
 * Code 39 needs no check digit and is read by every handheld scanner, which is why venues use it
 * for printed tickets. Booking references and ticket codes only use characters from its set.
 * <p>
 * The path is emitted in a coordinate space one unit tall, so the SVG can be stretched to any
 * height while keeping the bar widths exactly proportional.
 */
public final class Code39 {

    /** Width of a narrow element in path units. */
    public static final int NARROW = 1;
    /** Width of a wide element. The standard allows 2 to 3 times narrow; 3 scans most reliably. */
    public static final int WIDE = 3;
    /** Quiet zone on each side, in narrow widths. */
    public static final int QUIET = 10;

    /** Element patterns, bar-space-bar-..., where 1 marks a wide element. */
    private static final Map<Character, String> PATTERNS = Map.ofEntries(
            Map.entry('0', "000110100"), Map.entry('1', "100100001"), Map.entry('2', "001100001"),
            Map.entry('3', "101100000"), Map.entry('4', "000110001"), Map.entry('5', "100110000"),
            Map.entry('6', "001110000"), Map.entry('7', "000100101"), Map.entry('8', "100100100"),
            Map.entry('9', "001100100"), Map.entry('A', "100001001"), Map.entry('B', "001001001"),
            Map.entry('C', "101001000"), Map.entry('D', "000011001"), Map.entry('E', "100011000"),
            Map.entry('F', "001011000"), Map.entry('G', "000001101"), Map.entry('H', "100001100"),
            Map.entry('I', "001001100"), Map.entry('J', "000011100"), Map.entry('K', "100000011"),
            Map.entry('L', "001000011"), Map.entry('M', "101000010"), Map.entry('N', "000010011"),
            Map.entry('O', "100010010"), Map.entry('P', "001010010"), Map.entry('Q', "000000111"),
            Map.entry('R', "100000110"), Map.entry('S', "001000110"), Map.entry('T', "000010110"),
            Map.entry('U', "110000001"), Map.entry('V', "011000001"), Map.entry('W', "111000000"),
            Map.entry('X', "010010001"), Map.entry('Y', "110010000"), Map.entry('Z', "011010000"),
            Map.entry('-', "010000101"), Map.entry('.', "110000100"), Map.entry(' ', "011000100"),
            Map.entry('*', "010010100"));

    private Code39() {
    }

    /**
     * A rendered barcode.
     *
     * @param text  the encoded text, without start/stop characters
     * @param width total width in path units, including both quiet zones
     * @param path  SVG path data, one closed rectangle per bar, one unit tall
     */
    public record Barcode(String text, int width, String path) {
    }

    /**
     * Encodes {@code text} as Code 39.
     *
     * @throws IllegalArgumentException if the text is empty or contains a character outside the
     *                                  Code 39 set (the {@code *} delimiter is not allowed inside)
     */
    public static Barcode encode(String text) {
        if (text == null || text.isEmpty()) {
            throw new IllegalArgumentException("Nothing to encode");
        }
        String upper = text.toUpperCase(Locale.ROOT);
        for (char c : upper.toCharArray()) {
            if (c == '*' || !PATTERNS.containsKey(c)) {
                throw new IllegalArgumentException("Character '" + c + "' cannot be encoded in Code 39");
            }
        }

        String framed = "*" + upper + "*";
        StringBuilder path = new StringBuilder(framed.length() * 60);
        int x = QUIET;
        for (int c = 0; c < framed.length(); c++) {
            String pattern = PATTERNS.get(framed.charAt(c));
            for (int element = 0; element < 9; element++) {
                int w = pattern.charAt(element) == '1' ? WIDE : NARROW;
                boolean isBar = element % 2 == 0;
                if (isBar) {
                    path.append('M').append(x).append(" 0h").append(w).append("v1h-").append(w).append('z');
                }
                x += w;
            }
            if (c < framed.length() - 1) {
                x += NARROW; // inter-character gap
            }
        }
        return new Barcode(upper, x + QUIET, path.toString());
    }

    /** Width one character occupies, excluding the inter-character gap. */
    static int characterWidth() {
        return 6 * NARROW + 3 * WIDE;
    }

    static String patternOf(char c) {
        return PATTERNS.get(c);
    }

    static Iterable<Character> alphabet() {
        return PATTERNS.keySet();
    }
}
