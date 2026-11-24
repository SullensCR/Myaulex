package myau.platform;

import java.awt.Desktop;
import java.net.URI;

public final class DesktopIntegration {
    private DesktopIntegration() {}
    public static boolean openURL(String address) {
        try {
            URI uri=URI.create(address);
            if (System.getProperty("os.name").equals("Linux")) new ProcessBuilder("xdg-open",uri.toString()).start();
            else Desktop.getDesktop().browse(uri);
            return true;
        } catch (Exception failure) {
            org.apache.logging.log4j.LogManager.getLogger("Myaulex").warn("Could not open desktop link",failure);
            return false;
        }
    }
}
