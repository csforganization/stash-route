package dev.stashroute.client;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SearchQueryTest {
    @Test
    void preservesLiteralNameAndIdSearchWhenOptionalMatcherIsUnavailable() {
        var query = new SearchQuery("  DIA mond ", (name, term) -> fail("pinyin fallback must not be called"));
        assertTrue(query.matches("minecraft:diamond", "钻石"));
        assertFalse(new SearchQuery("dia mond", (name, term) -> false).matches("minecraft:emerald", "钻石"));
        assertTrue(new SearchQuery("钻石", (name, term) -> false).matches("minecraft:diamond", "钻石"));
    }

    @Test
    void defaultMatcherKeepsOrdinarySearchWorkingWithoutTheOptionalMod() {
        assertTrue(new SearchQuery("minecraft: 钻石").matches("minecraft:diamond", "钻石"));
        assertFalse(new SearchQuery("zuanshi").matches("minecraft:diamond", "钻石"));
    }

    @Test
    void supplementsNameMatchesWithOptionalPinyinForEveryTerm() {
        var query = new SearchQuery("zuan shi", (name, term) ->
                name.equals("钻石") && (term.equals("zuan") || term.equals("shi")));
        assertTrue(query.matches("minecraft:diamond", "钻石"));
        assertFalse(new SearchQuery("zuan unknown", (name, term) -> term.equals("zuan"))
                .matches("minecraft:diamond", "钻石"));
    }

    @Test
    void emptyQueriesAndMixedIdAndNameTermsRemainSupported() {
        var query = new SearchQuery("minecraft: zuan", (name, term) -> term.equals("zuan"));
        assertTrue(query.matches("minecraft:diamond", "钻石"));
        assertFalse(query.matches("other:emerald", "钻石"));
        assertTrue(new SearchQuery("  ", (name, term) -> false).isEmpty());
        assertTrue(new SearchQuery("  ", (name, term) -> false).matches("minecraft:diamond", "钻石"));
    }
}
