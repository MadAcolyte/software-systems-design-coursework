package phishing_simulation.com.phishing_simulation_system.service.template;

import java.io.IOException;
import java.nio.file.Path;

public interface TemplateImporter {
    ImportedTemplate importTemplate(Path path) throws IOException;
}
