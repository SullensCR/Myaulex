package myau.benchmark;

import java.util.ArrayList;
import java.util.List;
import myau.command.CommandManager;
import org.junit.Test;
import static org.junit.Assert.*;

public class BenchmarkCommandsTest {
    @Test public void diagnosticCommandsAreLocalAndRemainIdleUntilExplicitStart() {
        List<String> messages = new ArrayList<>();
        CommandManager commands = new CommandManager(messages::add);
        assertTrue(commands.intercept(".benchmark status"));
        assertTrue(commands.intercept(".profile status"));
        assertTrue(messages.get(0).contains("idle"));
        assertTrue(messages.get(1).contains("idle"));
        assertTrue(commands.intercept(".benchmark invalid"));
        assertTrue(messages.get(2).contains("Use .benchmark"));
        assertFalse(commands.intercept("ordinary server chat"));
        assertFalse(BenchmarkRecorder.getInstance().isRecording());
    }
}
