package myau.network;

import com.mojang.patchy.BlockedServers;
import io.netty.channel.ChannelException;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.io.InputStreamReader;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.function.Predicate;
import org.apache.logging.log4j.LogManager;

/** Keeps Mojang's address checks when replacing its obsolete patched Netty Bootstrap. */
public final class ServerBlocklist {
    private static volatile Predicate<String> predicate;

    private ServerBlocklist() { }

    public static void check(InetAddress address) {
        if (isBlocked(address.getHostAddress()) || isBlocked(address.getHostName())) {
            throw new ChannelException(new ConnectException("Connection refused"));
        }
    }

    public static boolean isBlocked(String address) {
        Predicate<String> current = predicate;
        if (current == null) {
            synchronized (ServerBlocklist.class) {
                current = predicate;
                if (current == null) predicate = current = load();
            }
        }
        return current.test(address);
    }

    private static Predicate<String> load() {
        try {
            var connection = URI.create("https://sessionserver.mojang.com/blockedservers").toURL().openConnection();
            connection.setConnectTimeout(3000);
            connection.setReadTimeout(3000);
            try (var reader = new BufferedReader(new InputStreamReader(
                    connection.getInputStream(), StandardCharsets.ISO_8859_1))) {
                return new BlockedServers(reader.lines().toList());
            }
        } catch (IOException | UncheckedIOException e) {
            // Preserve Mojang's fail-open behavior when its list cannot be downloaded.
            LogManager.getLogger(ServerBlocklist.class).warn("Unable to load Mojang's server blocklist", e);
            return address -> false;
        }
    }
}
