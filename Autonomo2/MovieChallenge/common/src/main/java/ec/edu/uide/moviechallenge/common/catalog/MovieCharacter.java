package ec.edu.uide.moviechallenge.common.catalog;

import java.util.*;

/** Modelo interno del servidor: no debe serializarse como respuesta de un reto. */
public record MovieCharacter(String id, String name, String franchise, List<String> aliases,
                             String image, List<String> clues) {
    public MovieCharacter {
        requireText(id, "id");
        if (!id.matches("[a-z0-9]+(?:-[a-z0-9]+)*")) {
            throw new IllegalArgumentException("Identificador inválido: " + id);
        }
        requireText(name, "name");
        requireText(franchise, "franchise");
        requireText(image, "image");
        if (aliases == null || aliases.isEmpty()) {
            throw new IllegalArgumentException("Se requiere al menos un alias.");
        }
        if (clues == null || clues.size() != 4) {
            throw new IllegalArgumentException("Cada personaje requiere exactamente cuatro pistas.");
        }
        validateDistinct(aliases, "alias");
        validateDistinct(clues, "pista");
        aliases = List.copyOf(aliases);
        clues = List.copyOf(clues);
    }

    private static void requireText(String value, String field) {
        if (AnswerNormalizer.normalize(value).isEmpty()) {
            throw new IllegalArgumentException("El campo " + field + " no puede estar vacío.");
        }
    }

    private static void validateDistinct(List<String> values, String field) {
        Set<String> seen = new HashSet<>();
        for (String value : values) {
            requireText(value, field);
            if (!seen.add(AnswerNormalizer.normalize(value))) {
                throw new IllegalArgumentException("Valor duplicado de " + field + ": " + value);
            }
        }
    }
}
