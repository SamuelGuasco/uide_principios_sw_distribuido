package ec.edu.uide.moviechallenge.common.protocol;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.json.*;

public final class Protocol {
    public static final String VERSION = "1.0";
    public static final int MAX_MESSAGE_BYTES = 5 * 1024 * 1024;
    public static final int MAX_CHUNKS = 4096;

    private Protocol() { }

    public static Message request(MessageType type, JSONObject payload) throws ProtocolException {
        if (!type.isRequest()) { throw invalid("Se esperaba un tipo de solicitud."); }
        return create(type, UUID.randomUUID(), payload);
    }

    public static Message response(Message request, MessageType type, JSONObject payload)
            throws ProtocolException {
        if (!request.type().isRequest() || type.isRequest()) {
            throw invalid("Dirección de solicitud o respuesta incorrecta.");
        }
        return create(type, request.requestId(), payload);
    }

    public static Message event(MessageType type, JSONObject payload) throws ProtocolException {
        if (type.isRequest()) { throw invalid("Se esperaba un evento del servidor."); }
        return create(type, UUID.randomUUID(), payload);
    }

    public static Message error(UUID requestId, ErrorCode code, String message) throws ProtocolException {
        return create(MessageType.ERROR, requestId, new JSONObject()
                .put("code", code.name()).put("message", message));
    }

    public static Message create(MessageType type, UUID requestId, JSONObject payload)
            throws ProtocolException {
        if (type == null || requestId == null || payload == null) {
            throw invalid("Tipo, identificador y payload son obligatorios.");
        }
        validatePayload(type, payload);
        return new Message(type, requestId, payload);
    }

    public static byte[] serialize(Message message) throws ProtocolException {
        JSONObject header = new JSONObject().put("version", VERSION)
                .put("type", message.type().wireName()).put("requestId", message.requestId().toString());
        byte[] bytes = new JSONObject().put("header", header).put("payload", message.payload())
                .toString().getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_MESSAGE_BYTES) { throw invalid("Mensaje superior a 5 MiB."); }
        return bytes;
    }

    public static Message deserialize(byte[] bytes) throws ProtocolException {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_MESSAGE_BYTES) {
            throw invalid("Tamaño de mensaje inválido.");
        }
        try {
            // REPORT impide sustituir silenciosamente bytes UTF-8 corruptos.
            String text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
            JSONTokener tokens = new JSONTokener(text, new JSONParserConfiguration()
                    .withStrictMode().withMaxNestingDepth(64));
            Object value = tokens.nextValue();
            if (tokens.nextClean() != 0) { throw new JSONException("Contenido adicional"); }
            if (!(value instanceof JSONObject root)) { throw invalid("El sobre debe ser un objeto."); }
            JSONObject header = required(root, "header", JSONObject.class);
            UUID id = uuid(required(header, "requestId", String.class));
            try {
                JSONObject payload = required(root, "payload", JSONObject.class);
                String version = required(header, "version", String.class);
                String type = required(header, "type", String.class);
                if (!VERSION.equals(version)) {
                    throw new ProtocolException(ErrorCode.UNSUPPORTED_VERSION, "Versión de protocolo no soportada.");
                }
                return create(MessageType.fromWire(type), id, payload);
            } catch (ProtocolException ex) {
                throw new ProtocolException(ex.code(), ex.getMessage(), id);
            }
        } catch (JSONException | CharacterCodingException ex) {
            throw new ProtocolException(ErrorCode.INVALID_JSON, "JSON o codificación UTF-8 inválidos.");
        }
    }

    public static <T> T required(JSONObject object, String name, Class<T> type)
            throws ProtocolException {
        if (!object.has(name)) {
            throw new ProtocolException(ErrorCode.MISSING_FIELD, "Falta el campo: " + name);
        }
        Object value = object.get(name);
        if (!type.isInstance(value)) {
            throw new ProtocolException(ErrorCode.INVALID_FIELD, "Tipo incorrecto del campo: " + name);
        }
        return type.cast(value);
    }

    public static UUID uuid(String value) throws ProtocolException {
        try {
            UUID id = UUID.fromString(value);
            if (!id.toString().equals(value)) { throw new IllegalArgumentException(); }
            return id;
        } catch (IllegalArgumentException ex) {
            throw new ProtocolException(ErrorCode.INVALID_FIELD, "Se requiere UUID canónico en minúsculas.");
        }
    }

    private static void validatePayload(MessageType type, JSONObject payload) throws ProtocolException {
        if (type == MessageType.ERROR) {
            String code = required(payload, "code", String.class);
            String message = required(payload, "message", String.class);
            try { ErrorCode.valueOf(code); }
            catch (IllegalArgumentException ex) { throw invalid("Código de error desconocido."); }
            if (message.isBlank()) { throw invalid("El mensaje de error no puede estar vacío."); }
        }
        if (type == MessageType.IMAGE_CHUNK) {
            uuid(required(payload, "transferId", String.class));
            int index = required(payload, "chunkIndex", Integer.class);
            int total = required(payload, "totalChunks", Integer.class);
            String data = required(payload, "data", String.class);
            if (total < 1 || total > MAX_CHUNKS || index < 0 || index >= total
                    || data.isEmpty() || data.length() > 1024 || !data.matches("[A-Za-z0-9+/=]+")) {
                throw invalid("Fragmento de imagen inválido.");
            }
        }
    }

    private static ProtocolException invalid(String message) {
        return new ProtocolException(ErrorCode.INVALID_FIELD, message);
    }
}
