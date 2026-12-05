package ec.edu.uide.moviechallenge.common.protocol;

import java.util.Locale;

public enum MessageType {
    HELLO(true), START(true), GUESS(true), MORE(true), NEXT(true), LEADERBOARD(true),
    RESTART(true), QUIT(true), IMAGE_REQUEST(true), CATALOG_REQUEST(true),
    WELCOME(false), CHALLENGE(false), GUESS_RESULT(false), LEADERBOARD_RESULT(false),
    GAME_RESULT(false), BYE(false), ERROR(false), IMAGE_RESPONSE(false), IMAGE_CHUNK(false), CATALOG_RESPONSE(false);

    private final boolean request;

    MessageType(boolean request) { this.request = request; }
    public boolean isRequest() { return request; }
    public String wireName() { return name().toLowerCase(Locale.ROOT); }

    public static MessageType fromWire(String value) throws ProtocolException {
        for (MessageType type : values()) {
            if (type.wireName().equals(value)) { return type; }
        }
        throw new ProtocolException(ErrorCode.UNKNOWN_COMMAND, "Tipo de mensaje desconocido.");
    }
}
