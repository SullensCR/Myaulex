package myau.account;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import org.apache.logging.log4j.LogManager;

public final class TokenStores {
    private TokenStores() {}

    public static TokenStore system() {
        if (isLinux() && onPath("secret-tool")) {
            return new SecretToolTokenStore();
        }
        LogManager.getLogger("Myaulex-Auth")
                .warn("No supported OS keyring was found; sign-in will not persist across restarts");
        return new MemoryTokenStore();
    }

    static boolean onPath(String name) {
        String path = System.getenv("PATH");
        if (path == null || path.isBlank()) {
            return false;
        }
        for (String directory : path.split(File.pathSeparator)) {
            if (directory.isBlank()) {
                continue;
            }
            Path candidate = Path.of(directory, name);
            if (Files.isRegularFile(candidate) && Files.isExecutable(candidate)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isLinux() {
        return System.getProperty("os.name", "").toLowerCase().contains("linux");
    }
}
