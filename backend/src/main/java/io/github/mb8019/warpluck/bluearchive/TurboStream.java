package io.github.mb8019.warpluck.bluearchive;

import java.util.HashMap;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * React Router가 화면 데이터(*.data)를 보내는 turbo-stream 모양을 보통 JSON 트리로 푼다.
 *
 * <p>첫 줄이 값 목록(JSON 배열)이고, 값은 다른 값의 순번으로 서로를 가리킨다: 객체는 {"_키순번": 값순번},
 * 배열은 [값순번…], 문자열·숫자·참거짓은 그대로다. 음수 순번은 null·undefined 같은 특수값이고,
 * ["D", …] 같은 태그 배열은 날짜·Promise 등이다 (날짜는 그 값, 나머지는 null로 둔다). 둘째 줄부터의 늦게 오는 값은 쓰지 않는다.
 */
final class TurboStream {

    /** 값이 서로를 가리키며 도는 잘못된 데이터를 막는 깊이 (다 푼 값만 기억해 두므로 돌면 이 깊이에 닿는다) */
    private static final int MAX_DEPTH = 64;
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private final JsonNode values;
    private final Map<Integer, JsonNode> decoded = new HashMap<>();

    private TurboStream(JsonNode values) {
        this.values = values;
    }

    /** 첫 줄을 풀어 루트 값을 돌려준다. 모양이 다르면 IllegalArgumentException */
    static JsonNode decode(String body) {
        String first = body.strip();
        int newline = first.indexOf('\n');
        if (newline >= 0) {
            first = first.substring(0, newline);
        }
        JsonNode values = JsonMapper.shared().readTree(first);
        if (!values.isArray() || values.isEmpty()) {
            throw new IllegalArgumentException("not a turbo-stream payload");
        }
        return new TurboStream(values).value(0, 0);
    }

    private JsonNode value(int index, int depth) {
        if (index < 0) {
            return NODES.nullNode();
        }
        if (index >= values.size() || depth > MAX_DEPTH) {
            throw new IllegalArgumentException("bad turbo-stream reference");
        }
        JsonNode cached = decoded.get(index);
        if (cached != null) {
            return cached;
        }
        JsonNode raw = values.get(index);
        JsonNode out;
        if (raw.isObject()) {
            ObjectNode object = NODES.objectNode();
            for (Map.Entry<String, JsonNode> field : raw.properties()) {
                String key = field.getKey();
                if (!key.startsWith("_") || !field.getValue().isInt()) {
                    throw new IllegalArgumentException("bad turbo-stream object");
                }
                JsonNode name = values.get(Integer.parseInt(key.substring(1)));
                if (name == null || !name.isString()) {
                    throw new IllegalArgumentException("bad turbo-stream key");
                }
                object.set(name.asString(), value(field.getValue().asInt(), depth + 1));
            }
            out = object;
        } else if (raw.isArray()) {
            if (!raw.isEmpty() && raw.get(0).isString()) {
                // 태그가 붙은 값: 날짜만 그 값으로 쓰고 Promise 등은 null
                out = "D".equals(raw.get(0).asString()) && raw.size() > 1 ? raw.get(1) : NODES.nullNode();
            } else {
                ArrayNode array = NODES.arrayNode();
                for (JsonNode item : raw) {
                    if (!item.isInt()) {
                        throw new IllegalArgumentException("bad turbo-stream array");
                    }
                    array.add(value(item.asInt(), depth + 1));
                }
                out = array;
            }
        } else {
            out = raw;
        }
        decoded.put(index, out);
        return out;
    }
}
