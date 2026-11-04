package phishing_simulation.com.phishing_simulation_system.support;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestWatcher;

/** Prints one terminal status line for each test, including parameterized invocations. */
public final class ConsoleTestReporter implements TestWatcher {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm:ss.SSS");
    private static final String RESET = "\u001B[0m";

    @Override
    public void testSuccessful(ExtensionContext context) {
        report(context, "PASSED", "\u001B[32m");
    }

    @Override
    public void testFailed(ExtensionContext context, Throwable cause) {
        report(context, "FAILED", "\u001B[31m");
    }

    @Override
    public void testAborted(ExtensionContext context, Throwable cause) {
        report(context, "ABORTED", "\u001B[33m");
    }

    @Override
    public void testDisabled(ExtensionContext context, Optional<String> reason) {
        report(context, "SKIPPED", "\u001B[33m");
    }

    private static void report(ExtensionContext context, String status, String color) {
        var method = context.getRequiredTestMethod();
        var category = method.getAnnotation(org.junit.jupiter.api.Tag.class);
        String type = category == null ? "NEPRISKIRTAS" : category.value();
        var description = method.getAnnotation(org.junit.jupiter.api.DisplayName.class);
        String test = description == null ? method.getName() : description.value();
        String invocation = context.getDisplayName();
        if (method.isAnnotationPresent(org.junit.jupiter.params.ParameterizedTest.class)) {
            test += " (" + invocation + ")";
        }
        System.out.printf("[%s] [%s] %s %s%s%s%n",
                LocalTime.now().format(TIME), type, test, color, status, RESET);
    }
}