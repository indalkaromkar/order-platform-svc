package com.orderplatform.orderservice.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.orderplatform.orderservice.exception.BusinessValidationException;
import com.orderplatform.orderservice.exception.Violation;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * RFC 7396 JSON Merge Patch, with one extension for this service.
 *
 * <p>The standard algorithm: object members are merged recursively, a {@code null} member removes
 * the corresponding member, and anything else replaces the target value.
 *
 * <p>Extension: the {@code items} array is merged by {@code itemId} instead of being replaced, so a
 * caller can change a single line of an order. Items can neither be added nor removed with a patch.
 */
@Component
public class JsonMergePatchEngine {

    /** Order fields the server owns. A patch that mentions them is rejected. */
    public static final Set<String> IMMUTABLE_FIELDS = Set.of(
            "orderId", "createdAt", "createdBy", "version", "returnStartDate", "returnsUsed",
            "exchanges", "financialSummary", "totalAmount");

    /** Item fields the server owns. */
    public static final Set<String> IMMUTABLE_ITEM_FIELDS = Set.of("exchangedQuantity", "source");

    private final JsonMapper mapper;

    public JsonMergePatchEngine(JsonMapper mapper) {
        this.mapper = mapper;
    }

    /**
     * Applies a patch to a target document.
     *
     * @param target the current state of the order
     * @param patch  the patch document
     * @return the merged document
     */
    public JsonNode apply(JsonNode target, JsonNode patch) {
        if (patch == null || !patch.isObject()) {
            throw new BusinessValidationException(List.of(
                    new Violation("body", "INVALID_PATCH", "A merge patch must be a JSON object")));
        }

        rejectImmutableFields(patch, IMMUTABLE_FIELDS, "");

        ObjectNode effectivePatch = (ObjectNode) patch.deepCopy();
        JsonNode itemsPatch = effectivePatch.remove("items");

        JsonNode merged = merge(target, effectivePatch);

        if (itemsPatch != null) {
            merged = mergeItemsInto(merged, target, itemsPatch);
        }
        return merged;
    }

    private JsonNode mergeItemsInto(JsonNode merged, JsonNode target, JsonNode itemsPatch) {
        if (itemsPatch.isNull()) {
            throw new BusinessValidationException(List.of(
                    new Violation("items", "ITEMS_NOT_REMOVABLE", "Items cannot be removed with a patch; use PUT")));
        }
        if (!itemsPatch.isArray()) {
            throw new BusinessValidationException(List.of(
                    new Violation("items", "INVALID_PATCH", "items must be an array")));
        }

        JsonNode targetItems = target == null ? null : target.get("items");
        if (targetItems == null || !targetItems.isArray()) {
            return merged;
        }

        ArrayNode result = (ArrayNode) targetItems.deepCopy();
        for (JsonNode patchItem : itemsPatch) {
            if (!patchItem.isObject()) {
                throw new BusinessValidationException(List.of(
                        new Violation("items", "INVALID_PATCH", "Every patched item must be a JSON object")));
            }
            JsonNode itemIdNode = patchItem.get("itemId");
            if (itemIdNode == null || !itemIdNode.isTextual() || itemIdNode.asText().isBlank()) {
                throw new BusinessValidationException(List.of(
                        new Violation("items", "ITEM_ID_REQUIRED", "Every patched item must carry its itemId")));
            }
            String itemId = itemIdNode.asText();

            int index = indexOfItem(result, itemId);
            if (index < 0) {
                throw new BusinessValidationException(List.of(
                        new Violation("items", "UNKNOWN_ITEM_ID", "No item '" + itemId + "' exists on this order")));
            }

            rejectImmutableFields(patchItem, IMMUTABLE_ITEM_FIELDS, "items." + itemId);

            ObjectNode itemPatch = (ObjectNode) patchItem.deepCopy();
            itemPatch.remove("itemId");
            result.set(index, merge(result.get(index), itemPatch));
        }

        ObjectNode mergedObject = (ObjectNode) merged;
        mergedObject.set("items", result);
        return mergedObject;
    }

    private int indexOfItem(ArrayNode items, String itemId) {
        for (int i = 0; i < items.size(); i++) {
            JsonNode candidate = items.get(i);
            if (!candidate.isObject()) {
                continue;
            }
            JsonNode candidateId = candidate.get("itemId");
            if (candidateId != null && candidateId.isTextual() && itemId.equals(candidateId.asText())) {
                return i;
            }
        }
        return -1;
    }

    private void rejectImmutableFields(JsonNode node, Set<String> immutable, String path) {
        if (!node.isObject()) {
            return;
        }
        List<Violation> violations = new ArrayList<>();
        for (Map.Entry<String, JsonNode> entry : node.properties()) {
            if (immutable.contains(entry.getKey())) {
                String field = path.isEmpty() ? entry.getKey() : path + "." + entry.getKey();
                violations.add(new Violation(field, "IMMUTABLE_FIELD",
                        "Field '" + field + "' is managed by the server and cannot be patched"));
            }
        }
        if (!violations.isEmpty()) {
            throw new BusinessValidationException(violations);
        }
    }

    /**
     * The merge itself: object members are merged recursively, {@code null} removes a member and
     * everything else replaces the target value.
     */
    JsonNode merge(JsonNode target, JsonNode patch) {
        if (patch == null || !patch.isObject()) {
            return patch == null ? null : patch.deepCopy();
        }
        ObjectNode result = target != null && target.isObject()
                ? (ObjectNode) target.deepCopy()
                : mapper.createObjectNode();

        for (Map.Entry<String, JsonNode> entry : patch.properties()) {
            String key = entry.getKey();
            JsonNode value = entry.getValue();
            JsonNode existing = result.get(key);

            if (value.isNull()) {
                result.remove(key);
            } else if (value.isObject() && existing != null && existing.isObject()) {
                result.set(key, merge(existing, value));
            } else {
                result.set(key, value.deepCopy());
            }
        }
        return result;
    }
}
