package ec.edu.uide.moviechallenge.common.protocol;

import java.util.UUID;
import org.json.JSONObject;

/** Las copias evitan que un payload externo modifique un mensaje ya validado. */
public final class Message {
    private final MessageType type;
    private final UUID requestId;
    private final String payload;

    Message(MessageType type, UUID requestId, JSONObject payload) {
        this.type = type;
        this.requestId = requestId;
        this.payload = payload.toString();
    }

    public MessageType type() { return type; }
    public UUID requestId() { return requestId; }
    public JSONObject payload() { return new JSONObject(payload); }
}
