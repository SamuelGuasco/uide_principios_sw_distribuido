package ec.edu.uide.moviechallenge.common;

import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import ec.edu.uide.moviechallenge.common.protocol.*;
import static org.junit.jupiter.api.Assertions.*;

class ProtocolTest {
    private JSONObject envelope() throws Exception {
        return new JSONObject(new String(Protocol.serialize(Protocol.request(MessageType.HELLO,
                new JSONObject())), StandardCharsets.UTF_8));
    }

    private void expect(ErrorCode code, JSONObject json) {
        ProtocolException ex = assertThrows(ProtocolException.class,
                () -> Protocol.deserialize(json.toString().getBytes(StandardCharsets.UTF_8)));
        assertEquals(code, ex.code());
    }

    @Test void roundTripPreservesAccentsAndPayloadCopy() throws Exception {
        JSONObject payload = new JSONObject().put("name", "José: película, pingüino 🎬");
        Message message = Protocol.request(MessageType.HELLO, payload);
        payload.put("name", "changed");
        Message copy = Protocol.deserialize(Protocol.serialize(message));
        assertEquals(message.requestId(), copy.requestId());
        assertEquals(MessageType.HELLO, copy.type());
        assertEquals("José: película, pingüino 🎬", copy.payload().getString("name"));
        copy.payload().put("name", "changed again");
        assertEquals("José: película, pingüino 🎬", copy.payload().getString("name"));
    }

    @Test void allMessageTypesRoundTrip() throws Exception {
        for (MessageType type : MessageType.values()) {
            JSONObject payload = new JSONObject();
            if (type == MessageType.ERROR) { payload.put("code", "INTERNAL_ERROR").put("message", "Error interno."); }
            if (type == MessageType.IMAGE_CHUNK) {
                payload.put("transferId", UUID.randomUUID().toString()).put("chunkIndex", 0)
                        .put("totalChunks", 1).put("data", "AAAA");
            }
            Message message = Protocol.create(type, UUID.randomUUID(), payload);
            assertEquals(type, Protocol.deserialize(Protocol.serialize(message)).type());
        }
    }

    @Test void responsesCorrelateAndEventsHaveUniqueIds() throws Exception {
        Message request = Protocol.request(MessageType.START, new JSONObject());
        assertEquals(request.requestId(), Protocol.response(request, MessageType.CHALLENGE,
                new JSONObject()).requestId());
        assertNotEquals(Protocol.event(MessageType.CHALLENGE, new JSONObject()).requestId(),
                Protocol.event(MessageType.CHALLENGE, new JSONObject()).requestId());
        assertThrows(ProtocolException.class, () -> Protocol.request(MessageType.WELCOME, new JSONObject()));
        assertThrows(ProtocolException.class, () -> Protocol.event(MessageType.HELLO, new JSONObject()));
        assertThrows(ProtocolException.class, () -> Protocol.response(request, MessageType.HELLO, new JSONObject()));
    }

    @ParameterizedTest @ValueSource(strings = {"header", "payload"})
    void requiredEnvelopeFields(String field) throws Exception {
        JSONObject json = envelope(); json.remove(field); expect(ErrorCode.MISSING_FIELD, json);
    }

    @ParameterizedTest @ValueSource(strings = {"version", "type", "requestId"})
    void requiredHeaderFields(String field) throws Exception {
        JSONObject json = envelope(); json.getJSONObject("header").remove(field);
        expect(ErrorCode.MISSING_FIELD, json);
    }

    @ParameterizedTest @ValueSource(strings = {"version", "type", "requestId"})
    void headerTypes(String field) throws Exception {
        JSONObject json = envelope(); json.getJSONObject("header").put(field, 1);
        expect(ErrorCode.INVALID_FIELD, json);
    }

    @Test void invalidEnvelopeTypes() throws Exception {
        JSONObject json = envelope(); json.put("payload", JSONObject.NULL); expect(ErrorCode.INVALID_FIELD, json);
        json = envelope(); json.put("header", "text"); expect(ErrorCode.INVALID_FIELD, json);
    }

    @Test void unsupportedVersion() throws Exception {
        JSONObject json = envelope(); json.getJSONObject("header").put("version", "2.0");
        expect(ErrorCode.UNSUPPORTED_VERSION, json);
    }

    @Test void unknownCommand() throws Exception {
        JSONObject json = envelope(); json.getJSONObject("header").put("type", "dance");
        expect(ErrorCode.UNKNOWN_COMMAND, json);
    }

    @ParameterizedTest @ValueSource(strings = {"not-a-uuid", "1-1-1-1-1", ""})
    void invalidUuid(String id) throws Exception {
        JSONObject json = envelope(); json.getJSONObject("header").put("requestId", id);
        expect(ErrorCode.INVALID_FIELD, json);
    }

    @ParameterizedTest @ValueSource(strings = {"{", "{'header': {}}", "{header: {}}", "{} trailing", "{\"a\":1,\"a\":2}"})
    void malformedJson(String json) {
        assertEquals(ErrorCode.INVALID_JSON, assertThrows(ProtocolException.class,
                () -> Protocol.deserialize(json.getBytes(StandardCharsets.UTF_8))).code());
    }

    @Test void invalidUtf8AndRootAndSize() {
        assertEquals(ErrorCode.INVALID_JSON, assertThrows(ProtocolException.class,
                () -> Protocol.deserialize(new byte[] {(byte) 0xc3, 0x28})).code());
        assertThrows(ProtocolException.class, () -> Protocol.deserialize("[]".getBytes(StandardCharsets.UTF_8)));
        assertThrows(ProtocolException.class, () -> Protocol.deserialize(new byte[Protocol.MAX_MESSAGE_BYTES + 1]));
    }

    @Test void errorPayloadIsValidated() throws Exception {
        UUID id = UUID.randomUUID();
        Message error = Protocol.error(id, ErrorCode.INTERNAL_ERROR, "No se pudo procesar la solicitud.");
        assertEquals(id, Protocol.deserialize(Protocol.serialize(error)).requestId());
        assertEquals("INTERNAL_ERROR", error.payload().getString("code"));
        assertThrows(ProtocolException.class, () -> Protocol.create(MessageType.ERROR, id, new JSONObject()));
        assertThrows(ProtocolException.class, () -> Protocol.error(id, ErrorCode.INTERNAL_ERROR, " "));
        assertThrows(ProtocolException.class, () -> Protocol.create(MessageType.ERROR, id,
                new JSONObject().put("code", "OTHER").put("message", "Error")));
    }
}
