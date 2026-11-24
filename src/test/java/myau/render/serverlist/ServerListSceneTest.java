package myau.render.serverlist;

import static org.junit.Assert.assertFalse;
import org.junit.Test;

public class ServerListSceneTest {
    @Test public void everyViaVersionHasAnUpdateName() {
        for (var version : myau.network.ViaMCP.availableVersions()) {
            assertFalse(version.getName(), ServerListScene.updateName(version.getName()).isBlank());
        }
    }
}
