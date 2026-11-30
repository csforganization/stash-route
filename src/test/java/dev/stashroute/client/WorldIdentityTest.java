package dev.stashroute.client;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class WorldIdentityTest {
    @Test void keepsServerPortButDoesNotSplitOnDefaultPortOrHostCase() {
        assertEquals("server:example.org:25565", WorldIdentity.server("ExAmPlE.ORG"));
        assertEquals(WorldIdentity.server("example.org"), WorldIdentity.server("example.org:25565"));
        assertNotEquals(WorldIdentity.server("example.org:25566"), WorldIdentity.server("example.org"));
        assertEquals("server:[::1]:25565", WorldIdentity.server("[::1]:25565"));
        assertNull(WorldIdentity.server(""));
        assertNull(WorldIdentity.server(null));
    }

    @Test void bindsALocalSaveToItsDirectoryNotItsDisplayName() {
        assertEquals(WorldIdentity.local(Path.of("saves", "World")), WorldIdentity.local(Path.of("saves", ".", "World")));
        assertNotEquals(WorldIdentity.local(Path.of("saves", "World")), WorldIdentity.local(Path.of("other", "World")));
    }
}
