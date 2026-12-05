package ec.edu.uide.moviechallenge.common.protocol;

import java.util.UUID;

/** Error controlado: su mensaje es seguro para incluirlo en una respuesta. */
public final class ProtocolException extends Exception {
    private final ErrorCode code;
    private final UUID requestId;

    public ProtocolException(ErrorCode code, String message) {
        this(code, message, null);
    }

    public ProtocolException(ErrorCode code, String message, UUID requestId) {
        super(message);
        this.code = code;
        this.requestId = requestId;
    }

    public UUID requestId() { return requestId; }

    public ErrorCode code() {
        return code;
    }
}
