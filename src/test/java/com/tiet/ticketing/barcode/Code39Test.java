package com.tiet.ticketing.barcode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Structural checks against the Code 39 specification. The encoding itself was also verified
 * independently by decoding rendered barcodes with the ZXing library (see docs/test-evidence.txt).
 */
class Code39Test {

    private static final Pattern BAR = Pattern.compile("M(\\d+) 0h(\\d+)v1h-\\d+z");

    @Test
    @DisplayName("every character has five bars, four spaces, and exactly three wide elements")
    void everyPatternFollowsTheSpec() {
        for (Character c : Code39.alphabet()) {
            String pattern = Code39.patternOf(c);
            assertThat(pattern).as("pattern for '%s'", c).hasSize(9);
            assertThat(pattern.chars().filter(ch -> ch == '1').count()).as("wide count for '%s'", c).isEqualTo(3);
        }
    }

    @Test
    @DisplayName("no two characters share a pattern, so every barcode decodes unambiguously")
    void patternsAreUnique() {
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Character c : Code39.alphabet()) {
            assertThat(seen.add(Code39.patternOf(c))).as("duplicate pattern for '%s'", c).isTrue();
        }
    }

    @Test
    @DisplayName("the total width matches quiet zones, framed characters and gaps")
    void widthIsExact() {
        Code39.Barcode code = Code39.encode("SS8W4SV8");
        int characters = "SS8W4SV8".length() + 2; // plus start and stop
        int expected = 2 * Code39.QUIET + characters * Code39.characterWidth() + (characters - 1) * Code39.NARROW;
        assertThat(code.width()).isEqualTo(expected);
    }

    @Test
    @DisplayName("five bars per character, all inside the quiet zones")
    void barsStayInsideQuietZones() {
        Code39.Barcode code = Code39.encode("TKT-ABC234");
        Matcher m = BAR.matcher(code.path());
        int bars = 0;
        int lastEnd = 0;
        while (m.find()) {
            int x = Integer.parseInt(m.group(1));
            int w = Integer.parseInt(m.group(2));
            assertThat(x).isGreaterThanOrEqualTo(Code39.QUIET).isGreaterThan(lastEnd - 1);
            assertThat(w).isIn(Code39.NARROW, Code39.WIDE);
            lastEnd = x + w;
            bars++;
        }
        assertThat(bars).isEqualTo(("TKT-ABC234".length() + 2) * 5);
        assertThat(lastEnd).isEqualTo(code.width() - Code39.QUIET);
    }

    @Test
    @DisplayName("lower case is encoded as upper case, as Code 39 has no lower case")
    void lowerCaseIsNormalised() {
        assertThat(Code39.encode("ss8w").path()).isEqualTo(Code39.encode("SS8W").path());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "A*B", "naïve", "TKT_1"})
    @DisplayName("characters outside the Code 39 set are rejected")
    void invalidTextIsRejected(String text) {
        assertThatThrownBy(() -> Code39.encode(text)).isInstanceOf(IllegalArgumentException.class);
    }
}
