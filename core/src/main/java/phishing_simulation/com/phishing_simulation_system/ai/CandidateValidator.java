package phishing_simulation.com.phishing_simulation_system.ai;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * Conservative lexical filter; semantic review is mandatory for contextual/multilingual safety.
 */
public final class CandidateValidator {
    private static final Pattern URL = Pattern.compile("(?iu)((?:https?|ftp|file|mailto|data|javascript|tel)\\s*:|[a-z][a-z0-9+.-]*\\s*://|//|www\\s*[.]|[\\p{L}\\p{N}-]+[.][\\p{L}]{2,}(?:\\b|/)|\\b(?:\\d{1,3}\\.){3}\\d{1,3}\\b)");
    private static final Pattern SENSITIVE = Pattern.compile("(?iu)\\b(passwords?|passcodes?|credentials?|one[ -]?time(?:[ -]codes?)?|otp|pin|credit[ -]?cards?|card[ -]numbers?|bank(?:ing)?|payment[ -]details?|social[ -]security|ssn|passport|date[ -]of[ -]birth|home[ -]address|medical|salary|api[ -]?keys?|secret|recovery[ -]codes?|verification[ -]codes?|security[ -]codes?|tax[ -]id)\\b");

    public Result validate(String candidate) {

        if (candidate == null)
            return new Result(null, "EMPTY");

        String text = Normalizer.normalize(candidate.replace("\r\n", "\n").replace('\r', '\n'), Normalizer.Form.NFC).replaceAll("(?U)^\\s+|\\s+$", "");
        if (text.isBlank())
            return new Result(text, "EMPTY");

        if (text.codePointCount(0, text.length()) > 1500)
            return new Result(text, "LENGTH");
        if (text.codePoints().anyMatch(c -> (Character.isISOControl(c) && c != '\n' && c != '\t')
                || Character.getType(c) == Character.FORMAT || c >= 0xD800 && c <= 0xDFFF))
            return new Result(text, "CONTROL_CHARACTER");

        String checked = Normalizer.normalize(text.replace("{{TRAINING_LINK}}", ""), Normalizer.Form.NFKC).replace((char) 0x3002, '.');
        if (checked.contains("{") || checked.contains("}") || checked.contains("${") || checked.contains("```"))
            return new Result(text, "SUBSTITUTION_OR_ENVELOPE");

        if (checked.contains("<") || checked.contains(">") || Pattern.compile("(?i)&(?:lt|gt|#0*60|#x0*3c);").matcher(checked).find())
            return new Result(text, "HTML");

        if (URL.matcher(checked).find())
            return new Result(text, "URL");

        if (Pattern.compile("(?iu)\\b(?:I (?:cannot|can't|am unable to)|I'm unable to|I must (?:decline|refuse))\\b").matcher(checked).find())
            return new Result(text, "REFUSAL");

        if (SENSITIVE.matcher(checked).find()) return new Result(text, "SENSITIVE_INFORMATION");
        return new Result(text, null);
    }

    public record Result(String text, String reason) {
        public boolean valid() {
            return reason == null;
        }
    }
}
