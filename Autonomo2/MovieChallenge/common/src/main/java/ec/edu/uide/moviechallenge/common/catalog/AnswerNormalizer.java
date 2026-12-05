package ec.edu.uide.moviechallenge.common.catalog;

import java.text.Normalizer;
import java.util.Locale;

public final class AnswerNormalizer {
    private AnswerNormalizer() { }

    public static String normalize(String answer) {
        if (answer == null) { return ""; }
        // NFD separa letra y acento; no se corrigen errores ni se buscan semejanzas.
        return Normalizer.normalize(answer, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT)
                .replaceAll("(?U)\\s+", " ").strip();
    }
}
