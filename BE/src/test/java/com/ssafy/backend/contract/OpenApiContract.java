package com.ssafy.backend.contract;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * 두 OpenAPI 문서의 계약 차이를 찾는다.
 *
 * <p>계약으로 보는 것: 경로·메서드, 파라미터(이름·위치·필수·스키마), 요청 본문 스키마, 응답 코드와 응답 스키마.
 * {@code $ref}는 풀어서 비교하므로 스키마 클래스 이름만 바뀐 것은 차이가 아니고, 응답 JSON 모양이 바뀐 것은 차이다.
 * 설명·예시·태그 같은 문서 문구와 {@code servers}·{@code info}는 계약이 아니라서 보지 않는다.
 *
 * <p>문서 문구 키({@code title}, {@code description} 등)는 {@code properties} 아래에서는 필드 이름이다
 * (예: 상품 응답의 {@code title}). 그 자리에서는 지우지 않아야 필드가 사라진 것을 잡는다.
 */
final class OpenApiContract {

    private static final Set<String> DOC_KEYS = Set.of(
            "description", "summary", "example", "examples", "tags", "operationId", "title", "externalDocs");

    // 이 키의 값은 "필드 이름 → 스키마" 맵이다.
    private static final Set<String> NAME_MAP_KEYS = Set.of("properties", "patternProperties");

    private static final Set<String> HTTP_METHODS = Set.of(
            "get", "put", "post", "delete", "options", "head", "patch", "trace");

    private static final List<String> PARTS = List.of("params", "requestBody", "responses");

    // 연산 하나에서 보여 줄 차이 위치 수. 공통 스키마가 바뀌면 같은 위치가 여러 연산에 반복된다.
    private static final int MAX_PLACES_PER_PART = 5;

    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    private OpenApiContract() {
    }

    /** 차이를 사람이 읽는 줄로 돌려준다. 비어 있으면 계약이 같다. */
    static List<String> diff(JsonNode expected, JsonNode actual) {
        Map<String, JsonNode> before = operations(expected);
        Map<String, JsonNode> after = operations(actual);
        List<String> diffs = new ArrayList<>();
        for (String key : before.keySet()) {
            if (!after.containsKey(key)) {
                diffs.add("- 사라짐    " + key);
            }
        }
        for (String key : after.keySet()) {
            if (!before.containsKey(key)) {
                diffs.add("+ 새로 생김 " + key);
            }
        }
        for (Map.Entry<String, JsonNode> op : before.entrySet()) {
            JsonNode other = after.get(op.getKey());
            if (other == null) {
                continue;
            }
            for (String part : PARTS) {
                List<String> places = new ArrayList<>();
                differences(op.getValue().get(part), other.get(part), part, places);
                places.stream().limit(MAX_PLACES_PER_PART)
                        .forEach(place -> diffs.add("~ 달라짐   " + op.getKey() + "  " + place));
                if (places.size() > MAX_PLACES_PER_PART) {
                    diffs.add("            … " + (places.size() - MAX_PLACES_PER_PART) + "곳 더");
                }
            }
        }
        return diffs;
    }

    /** 문서의 연산 수. 비교할 것이 없는 스냅샷으로 통과하지 않게 확인하는 데 쓴다. */
    static int operationCount(JsonNode doc) {
        return operations(doc).size();
    }

    /**
     * 스냅샷으로 남길 형태. 문서 문구 키를 지우고(필드 이름은 남긴다) 키를 정렬한다. {@code $ref}는 풀지 않는다.
     * {@code info}는 OpenAPI 문서의 필수 항목이라 그대로 둔다.
     *
     * <p>비교하지 않는 설명·예시를 남기지 않아 스냅샷이 설명 수정 때문에 낡지 않고, 다시 만들면 계약이 바뀐 곳만
     * diff에 나온다.
     */
    static JsonNode contractOnly(JsonNode doc) {
        ObjectNode out = NODES.objectNode();
        for (String key : new TreeSet<>(doc.propertyNames())) {
            if ("servers".equals(key) || DOC_KEYS.contains(key)) {
                continue;
            }
            out.set(key, "info".equals(key) ? doc.get(key) : stripDocs(doc.get(key), false));
        }
        return out;
    }

    private static JsonNode stripDocs(JsonNode node, boolean nameMap) {
        if (node.isArray()) {
            ArrayNode out = NODES.arrayNode();
            node.forEach(element -> out.add(stripDocs(element, false)));
            return out;
        }
        if (!node.isObject()) {
            return node;
        }
        ObjectNode out = NODES.objectNode();
        for (String key : new TreeSet<>(node.propertyNames())) {
            if (!nameMap && DOC_KEYS.contains(key)) {
                continue;
            }
            out.set(key, stripDocs(node.get(key), !nameMap && NAME_MAP_KEYS.contains(key)));
        }
        return out;
    }

    private static Map<String, JsonNode> operations(JsonNode doc) {
        Map<String, JsonNode> ops = new TreeMap<>();
        for (Map.Entry<String, JsonNode> path : doc.path("paths").properties()) {
            JsonNode item = path.getValue();
            for (Map.Entry<String, JsonNode> entry : item.properties()) {
                if (!HTTP_METHODS.contains(entry.getKey())) {
                    continue;
                }
                JsonNode op = entry.getValue();
                ObjectNode normalized = NODES.objectNode();
                normalized.set("params", parameters(item, op, doc));
                normalized.set("requestBody", normalize(op.get("requestBody"), doc, Set.of(), false));
                normalized.set("responses", normalize(op.get("responses"), doc, Set.of(), false));
                ops.put(entry.getKey().toUpperCase() + " " + path.getKey(), normalized);
            }
        }
        return ops;
    }

    private static ArrayNode parameters(JsonNode item, JsonNode op, JsonNode doc) {
        List<JsonNode> params = new ArrayList<>();
        item.path("parameters").forEach(p -> params.add(normalize(p, doc, Set.of(), false)));
        op.path("parameters").forEach(p -> params.add(normalize(p, doc, Set.of(), false)));
        params.sort(Comparator.comparing(p -> p.path("in").asString("") + ":" + p.path("name").asString("")));
        ArrayNode out = NODES.arrayNode();
        for (JsonNode p : params) {
            ObjectNode param = NODES.objectNode();
            param.set("name", orNull(p.get("name")));
            param.set("in", orNull(p.get("in")));
            param.put("required", p.path("required").asBoolean(false));
            param.set("schema", orNull(p.get("schema")));
            out.add(param);
        }
        return out;
    }

    // $ref를 풀고 문서 문구 키를 지운다. 객체 키 순서는 비교에 영향이 없다(ObjectNode.equals는 맵 비교).
    private static JsonNode normalize(JsonNode node, JsonNode doc, Set<String> seen, boolean nameMap) {
        if (node == null || node.isMissingNode()) {
            return NODES.nullNode();
        }
        if (node.isArray()) {
            ArrayNode out = NODES.arrayNode();
            node.forEach(element -> out.add(normalize(element, doc, seen, false)));
            return out;
        }
        if (!node.isObject()) {
            return node;
        }
        JsonNode ref = node.get("$ref");
        if (!nameMap && ref != null && ref.isString()) {
            String pointer = ref.asString();
            if (seen.contains(pointer)) {
                // 자기 자신을 가리키는 스키마(트리 구조 등)는 한 번만 푼다.
                ObjectNode cycle = NODES.objectNode();
                cycle.put("$ref", pointer);
                return cycle;
            }
            Set<String> next = new HashSet<>(seen);
            next.add(pointer);
            return normalize(doc.at(pointer.replaceFirst("^#", "")), doc, next, false);
        }
        ObjectNode out = NODES.objectNode();
        for (String key : new TreeSet<>(node.propertyNames())) {
            if (!nameMap && DOC_KEYS.contains(key)) {
                continue;
            }
            boolean childIsNameMap = !nameMap && NAME_MAP_KEYS.contains(key);
            out.set(key, normalize(node.get(key), doc, seen, childIsNameMap));
        }
        return out;
    }

    private static void differences(JsonNode a, JsonNode b, String place, List<String> out) {
        if (a.equals(b)) {
            return;
        }
        if (a.isObject() && b.isObject()) {
            Set<String> keys = new TreeSet<>(a.propertyNames());
            keys.addAll(b.propertyNames());
            for (String key : keys) {
                JsonNode x = a.get(key);
                JsonNode y = b.get(key);
                String child = place + "." + key;
                if (x == null) {
                    out.add(child + " 새로 생김");
                } else if (y == null) {
                    out.add(child + " 사라짐");
                } else {
                    differences(x, y, child, out);
                }
            }
            return;
        }
        if (a.isArray() && b.isArray() && a.size() == b.size()) {
            for (int i = 0; i < a.size(); i++) {
                differences(a.get(i), b.get(i), place + "[" + i + "]", out);
            }
            return;
        }
        out.add(place + ": " + shorten(a) + " → " + shorten(b));
    }

    private static JsonNode orNull(JsonNode node) {
        return node == null || node.isMissingNode() ? NODES.nullNode() : node;
    }

    private static String shorten(JsonNode node) {
        String text = node.toString();
        return text.length() <= 80 ? text : text.substring(0, 77) + "...";
    }
}
