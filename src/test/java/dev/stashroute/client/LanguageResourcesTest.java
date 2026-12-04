package dev.stashroute.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class LanguageResourcesTest {
    private static final Pattern ARGUMENT = Pattern.compile("%(?:[0-9]+\\$)?s");

    @Test
    void bundledChineseAndEnglishUseTheSameKeysAndFormatArguments() throws Exception {
        var en = load("en_us");
        var zh = load("zh_cn");
        assertEquals(en.keySet(), zh.keySet());
        for (String key : en.keySet()) {
            String english = en.get(key).getAsString();
            String chinese = zh.get(key).getAsString();
            assertFalse(english.isBlank(), "en_us: " + key);
            assertFalse(chinese.isBlank(), "zh_cn: " + key);
            assertEquals(arguments(english), arguments(chinese), key);
        }
        assertEquals("StashRoute", en.get("modmenu.nameTranslation.stashroute").getAsString());
        assertEquals("聚合仓储", zh.get("modmenu.nameTranslation.stashroute").getAsString());
        assertEquals("聚合仓储", zh.get("key.category.stashroute.shortcuts").getAsString());
        assertEquals("Search stock", en.get("stashroute.panel.search").getAsString());
        assertEquals("搜索库存", zh.get("stashroute.panel.search").getAsString());
        assertEquals("New region", en.get("stashroute.region.new").getAsString());
        assertEquals("新建区域", zh.get("stashroute.region.new").getAsString());
    }

    private static List<String> arguments(String value) {
        return ARGUMENT.matcher(value).results().map(MatchResult::group).sorted().toList();
    }

    private static JsonObject load(String locale) throws Exception {
        try (var stream = LanguageResourcesTest.class.getResourceAsStream("/assets/stashroute/lang/" + locale + ".json")) {
            assertNotNull(stream, locale);
            return JsonParser.parseReader(new InputStreamReader(stream, StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }
}
