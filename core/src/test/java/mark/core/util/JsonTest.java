package mark.core.util;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class JsonTest {
    @Test
    void nestedStructuresRoundTripKeepingOrder() {
        Object value = Json.map("z", Arrays.asList(1.0, "two", true, false, null, Json.map()), "a",
            Json.map("list", List.of(List.of(), List.of(-3.5))));
        assertEquals(value, Json.parse(Json.write(value)));
        assertEquals("{\"z\":1,\"a\":2}", Json.write(Json.map("z", 1, "a", 2)));
    }

    @Test
    void stringsWithSpecialAndUnicodeCharactersRoundTrip() {
        String text = "quote\" slash\\ nl\n cr\r tab\t bell\u0007 nul\u0000 bs\b ff\f \u00e9 \u4e2d \ud83d\ude00 /";
        String written = Json.write(text);
        assertEquals(text, Json.parse(written));
        assertEquals(-1, written.indexOf('\n'));
        assertEquals(-1, written.indexOf('\u0007'));
    }

    @Test
    void readsStandardEscapes() {
        assertEquals("A\u00e9/\b\f", Json.parse("\"\\u0041\\u00E9\\/\\b\\f\""));
    }

    @Test
    void numbers() {
        assertEquals("[0,-7,2.5,0.1235,null,null]", Json.brief(Arrays.asList(0, -7L, 2.5f, 0.123456,
            Double.NaN, Double.POSITIVE_INFINITY)));
        assertEquals(List.of(-1.5, 2000.0, 0.03, 0.0),
            Json.parse(" [ -1.5 , 2E3 , 3e-2 , 0 ] "));
    }

    @Test
    void largeNumbersRoundTrip() {
        assertEquals(1e15, Json.parse(Json.write(1e15)));
        assertEquals(-1e18, Json.parse(Json.write(-1e18)));
    }

    @Test
    void malformedDocumentsAreRejected() {
        for (String bad : List.of("", "  ", "{", "[1,]", "{\"a\":1,}", "{\"a\" 1}", "{a:1}", "[1 2]", "\"open",
            "\"esc\\", "\"\\u12\"", "\"\\uzzzz\"", "tru", "nulls", "1 2", "--1", "1.2.3", "]", "{}x")) {
            assertThrows(IllegalArgumentException.class, () -> Json.parse(bad), () -> "accepted: " + bad);
        }
    }

    @Test
    void emptyContainersAndScalarsParse() {
        assertEquals(Map.of(), Json.parse("{ }"));
        assertEquals(List.of(), Json.parse("[\n]"));
        assertEquals(null, Json.parse("null"));
    }
}
