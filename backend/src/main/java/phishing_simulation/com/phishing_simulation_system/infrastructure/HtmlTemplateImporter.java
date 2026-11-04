package phishing_simulation.com.phishing_simulation_system.infrastructure;

import phishing_simulation.com.phishing_simulation_system.service.template.ImportedTemplate;
import phishing_simulation.com.phishing_simulation_system.service.template.TemplateImporter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Reads a UTF-8 HTML email template without depending on JavaFX. */
public class HtmlTemplateImporter implements TemplateImporter {
    private static final long MAX_FILE_BYTES = 2L * 1024 * 1024;
    private static final Pattern TITLE_PATTERN = Pattern.compile(
            "<title[^>]*>(.*?)</title>", Pattern.CASE_INSENSITIVE | Pattern.DOTALL);

    @Override
    public ImportedTemplate importTemplate(Path path) throws IOException {
        Objects.requireNonNull(path, "Template file is required");
        if (!Files.isRegularFile(path)) {
            throw new IllegalArgumentException("Select an existing HTML file.");
        }
        if (Files.size(path) > MAX_FILE_BYTES) {
            throw new IllegalArgumentException("Template file must be 2 MB or smaller.");
        }

        String bodyHtml = Files.readString(path, StandardCharsets.UTF_8);
        if (bodyHtml.isBlank()) {
            throw new IllegalArgumentException("Template file must not be empty.");
        }

        Matcher matcher = TITLE_PATTERN.matcher(bodyHtml);
        String suggestedTitle = matcher.find()
                ? matcher.group(1).replaceAll("<[^>]+>", "").strip()
                : fileNameWithoutExtension(path);
        if (suggestedTitle.isBlank()) {
            suggestedTitle = "Imported template";
        }
        return new ImportedTemplate(suggestedTitle, bodyHtml);
    }

    private static String fileNameWithoutExtension(Path path) {
        String fileName = path.getFileName().toString();
        int extensionStart = fileName.lastIndexOf('.');
        return extensionStart > 0 ? fileName.substring(0, extensionStart) : fileName;
    }
}
