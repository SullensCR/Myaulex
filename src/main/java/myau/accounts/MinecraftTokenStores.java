package myau.accounts;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

public final class MinecraftTokenStores {
    private MinecraftTokenStores() {}

    public static MinecraftTokenStore system() {
        if (System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("linux")) {
            String path = System.getenv("PATH");
            if (path != null) for (String directory : path.split(File.pathSeparator)) {
                if (directory.isBlank()) continue;
                Path tool = Path.of(directory, "secret-tool");
                if (Files.isRegularFile(tool) && Files.isExecutable(tool)) return new SecretToolMinecraftTokenStore(tool);
            }
        }
        return new MemoryMinecraftTokenStore();
    }
}
