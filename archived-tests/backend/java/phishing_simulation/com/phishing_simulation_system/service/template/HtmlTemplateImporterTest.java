package phishing_simulation.com.phishing_simulation_system.service.template;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import phishing_simulation.com.phishing_simulation_system.infrastructure.HtmlTemplateImporter;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HtmlTemplateImporterTest {
    private final HtmlTemplateImporter importer = new HtmlTemplateImporter();

    @Test
    void importsHtmlAndUsesItsTitle(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("account-alert.html");
        String html = "<html><head><title>Account Alert</title></head><body>Review</body></html>";
        Files.writeString(file, html);

        ImportedTemplate imported = importer.importTemplate(file);

        assertEquals("Account Alert", imported.suggestedTitle());
        assertEquals(html, imported.bodyHtml());
    }

    @Test
    void usesFileNameWhenHtmlHasNoTitle(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("password-reset.htm");
        Files.writeString(file, "<html><body>Reset</body></html>");

        assertEquals("password-reset", importer.importTemplate(file).suggestedTitle());
    }

    @Test
    void rejectsEmptyFiles(@TempDir Path directory) throws IOException {
        Path file = directory.resolve("empty.html");
        Files.writeString(file, "   ");

        assertThrows(IllegalArgumentException.class, () -> importer.importTemplate(file));
    }
}
