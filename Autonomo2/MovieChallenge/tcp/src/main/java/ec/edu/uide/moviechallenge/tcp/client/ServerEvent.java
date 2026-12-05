package ec.edu.uide.moviechallenge.tcp.client;

import java.awt.image.BufferedImage;
import java.io.IOException;
import org.json.*;
import ec.edu.uide.moviechallenge.common.image.ImageUtils;
import ec.edu.uide.moviechallenge.common.protocol.*;

/** Valida las respuestas y decodifica imágenes en el receptor, nunca en el EDT. */
public record ServerEvent(Message message, BufferedImage image) {
    public static ServerEvent decode(Message message) throws IOException {
        JSONObject p = message.payload();
        try {
            switch (message.type()) {
                case WELCOME -> { text(p, "playerName"); text(p, "message"); integer(p, "durationSeconds", 1, 60); board(p, "leaderboard"); }
                case CHALLENGE -> {
                    progress(p); text(p, "clue"); integer(p, "clueNumber", 1, 4);
                    integer(p, "totalClues", 4, 4);
                }
                case GUESS_RESULT -> {
                    progress(p); text(p, "message"); bool(p, "correct"); integer(p, "pointsEarned", 0, 100);
                }
                case GAME_RESULT -> {
                    progress(p); String result = text(p, "result");
                    if (!result.equals("victory") && !result.equals("defeat")) { throw new JSONException("Resultado inválido"); }
                    text(p, "message"); text(p, "invitation"); bool(p, "playAgain"); board(p, "leaderboard");
                }
                case LEADERBOARD_RESULT -> board(p, "entries");
                case IMAGE_RESPONSE -> { }
                case ERROR -> { text(p, "code"); text(p, "message"); }
                case BYE -> text(p, "message");
                default -> throw new JSONException("Tipo de respuesta desconocido");
            }
            BufferedImage image = null;
            if (message.type() == MessageType.CHALLENGE || message.type() == MessageType.GAME_RESULT
                    || message.type() == MessageType.IMAGE_RESPONSE) {
                if (!text(p, "imageMimeType").equals("image/jpeg")) { throw new JSONException("Formato de imagen inesperado"); }
                image = ImageUtils.toBufferedImage(ImageUtils.decode(text(p, "imageBase64")));
            }
            return new ServerEvent(message, image);
        } catch (JSONException ex) { throw new IOException("El servidor envió una respuesta inválida."); }
    }

    private static void progress(JSONObject p) {
        integer(p, "score", 0, 300); integer(p, "correctGuesses", 0, 3); integer(p, "remainingSeconds", 0, 60);
    }
    private static void board(JSONObject p, String field) {
        JSONArray entries = p.getJSONArray(field);
        if (entries.length() > 10) { throw new JSONException("Clasificación demasiado extensa"); }
        for (int i = 0; i < entries.length(); i++) {
            JSONObject row = entries.getJSONObject(i); text(row, "playerName"); integer(row, "score", 0, 300);
            integer(row, "correctGuesses", 0, 3);
            String result = text(row, "result");
            if (!result.equals("victory") && !result.equals("defeat")) { throw new JSONException("Resultado inválido"); }
        }
    }
    private static String text(JSONObject p, String field) {
        Object value = p.get(field);
        if (!(value instanceof String text) || text.isBlank()) { throw new JSONException("Texto inválido"); }
        return text;
    }
    private static void integer(JSONObject p, String field, int min, int max) {
        Object value = p.get(field);
        if (!(value instanceof Integer number) || number < min || number > max) { throw new JSONException("Entero inválido"); }
    }
    private static void bool(JSONObject p, String field) {
        if (!(p.get(field) instanceof Boolean)) { throw new JSONException("Booleano inválido"); }
    }
}
