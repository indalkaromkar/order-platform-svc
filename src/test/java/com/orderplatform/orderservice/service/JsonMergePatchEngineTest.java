package com.orderplatform.orderservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.orderplatform.orderservice.exception.BusinessValidationException;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class JsonMergePatchEngineTest {

    private final JsonMapper mapper = JsonMapper.builder().build();
    private final JsonMergePatchEngine engine = new JsonMergePatchEngine(mapper);

    @Test
    void mergesNestedObjectsInsteadOfReplacingThem() {
        JsonNode target = mapper.readTree("""
                {"customerDetails":{"customerId":"C-1","phone":"+91","address":{"city":"Pune","state":"MH"}}}""");
        JsonNode patch = mapper.readTree("""
                {"customerDetails":{"phone":"+92","address":{"city":"Mumbai"}}}""");

        JsonNode merged = engine.apply(target, patch);

        assertThat(merged.at("/customerDetails/customerId").asText()).isEqualTo("C-1");
        assertThat(merged.at("/customerDetails/phone").asText()).isEqualTo("+92");
        assertThat(merged.at("/customerDetails/address/city").asText()).isEqualTo("Mumbai");
        assertThat(merged.at("/customerDetails/address/state").asText()).isEqualTo("MH");
    }

    @Test
    void removesAMemberWhenThePatchValueIsNull() {
        JsonNode target = mapper.readTree("{\"currency\":\"INR\",\"externalReference\":\"CART-1\"}");
        JsonNode patch = mapper.readTree("{\"externalReference\":null}");

        JsonNode merged = engine.apply(target, patch);

        assertThat(merged.has("externalReference")).isFalse();
        assertThat(merged.get("currency").asText()).isEqualTo("INR");
    }

    @Test
    void replacesScalars() {
        JsonNode target = mapper.readTree("{\"currency\":\"INR\"}");
        JsonNode patch = mapper.readTree("{\"currency\":\"USD\"}");

        assertThat(engine.apply(target, patch).get("currency").asText()).isEqualTo("USD");
    }

    @Test
    void mergesTheItemsArrayByItemId() {
        JsonNode target = mapper.readTree("""
                {"items":[{"itemId":"ITM-1","name":"Shirt","quantity":1},{"itemId":"ITM-2","name":"Shoe","quantity":2}]}""");
        JsonNode patch = mapper.readTree("""
                {"items":[{"itemId":"ITM-2","name":"New Shoe"}]}""");

        JsonNode merged = engine.apply(target, patch);

        assertThat(merged.at("/items").size()).isEqualTo(2);
        assertThat(merged.at("/items/0/name").asText()).isEqualTo("Shirt");
        assertThat(merged.at("/items/1/name").asText()).isEqualTo("New Shoe");
        assertThat(merged.at("/items/1/quantity").asInt()).isEqualTo(2);
    }

    @Test
    void rejectsAnUnknownItemId() {
        JsonNode target = mapper.readTree("{\"items\":[{\"itemId\":\"ITM-1\"}]}");
        JsonNode patch = mapper.readTree("{\"items\":[{\"itemId\":\"ITM-9\"}]}");

        assertThatThrownBy(() -> engine.apply(target, patch))
                .isInstanceOf(BusinessValidationException.class)
                .hasMessageContaining("ITM-9");
    }

    @Test
    void rejectsAPatchedItemWithoutAnItemId() {
        JsonNode target = mapper.readTree("{\"items\":[{\"itemId\":\"ITM-1\"}]}");
        JsonNode patch = mapper.readTree("{\"items\":[{\"name\":\"Shirt\"}]}");

        assertThatThrownBy(() -> engine.apply(target, patch))
                .isInstanceOf(BusinessValidationException.class)
                .hasMessageContaining("itemId");
    }

    @Test
    void rejectsRemovingTheItems() {
        JsonNode target = mapper.readTree("{\"items\":[{\"itemId\":\"ITM-1\"}]}");
        JsonNode patch = mapper.readTree("{\"items\":null}");

        assertThatThrownBy(() -> engine.apply(target, patch))
                .isInstanceOf(BusinessValidationException.class)
                .hasMessageContaining("Items cannot be removed");
    }

    @Test
    void rejectsAPatchOnAnImmutableField() {
        JsonNode target = mapper.readTree("{\"orderId\":\"ORD-1\"}");
        JsonNode patch = mapper.readTree("{\"orderId\":\"ORD-2\"}");

        assertThatThrownBy(() -> engine.apply(target, patch))
                .isInstanceOf(BusinessValidationException.class)
                .hasMessageContaining("orderId");
    }

    @Test
    void rejectsAPatchOnAnImmutableItemField() {
        JsonNode target = mapper.readTree("{\"items\":[{\"itemId\":\"ITM-1\"}]}");
        JsonNode patch = mapper.readTree("{\"items\":[{\"itemId\":\"ITM-1\",\"exchangedQuantity\":3}]}");

        assertThatThrownBy(() -> engine.apply(target, patch))
                .isInstanceOf(BusinessValidationException.class)
                .hasMessageContaining("exchangedQuantity");
    }

    @Test
    void rejectsAPatchThatIsNotAnObject() {
        JsonNode target = mapper.readTree("{}");

        assertThatThrownBy(() -> engine.apply(target, mapper.readTree("[1,2]")))
                .isInstanceOf(BusinessValidationException.class);
    }

    @Test
    void leavesTheTargetUnchanged() {
        JsonNode target = mapper.readTree("{\"currency\":\"INR\"}");
        JsonNode patch = mapper.readTree("{\"currency\":\"USD\"}");

        engine.apply(target, patch);

        assertThat(target.get("currency").asText()).isEqualTo("INR");
    }
}
