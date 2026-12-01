package dev.stashroute.client;

import java.util.List;
import java.util.Locale;
import java.util.function.BiPredicate;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;

/** All whitespace-delimited terms must match an ID or a displayed name. */
public final class SearchQuery {
    private static final Pattern TERM = Pattern.compile("\\S+", Pattern.UNICODE_CHARACTER_CLASS);
    private final List<String> terms;
    private final BiPredicate<String, String> pinyin;

    public SearchQuery(String query) {
        this(query, JeCharactersSearch::contains);
    }

    SearchQuery(String query, BiPredicate<String, String> pinyin) {
        terms = TERM.matcher(query.toLowerCase(Locale.ROOT)).results().map(MatchResult::group).toList();
        this.pinyin = pinyin;
    }

    public boolean isEmpty() { return terms.isEmpty(); }

    /** IDs are literal-only. JECharacters supplements rather than replaces literal name matching. */
    public boolean matches(String id, String... names) {
        if (isEmpty()) return true;
        String[] normalized = names.clone();
        for (int i = 0; i < normalized.length; i++) normalized[i] = normalized[i].toLowerCase(Locale.ROOT);
        for (String term : terms) {
            if (!id.contains(term) && !matchesName(term, normalized)) return false;
        }
        return true;
    }

    private boolean matchesName(String term, String[] names) {
        for (String name : names) if (name.contains(term)) return true;
        for (String name : names) if (!name.isEmpty() && pinyin.test(name, term)) return true;
        return false;
    }
}
