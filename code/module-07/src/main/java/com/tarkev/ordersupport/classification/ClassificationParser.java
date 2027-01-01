package com.tarkev.ordersupport.classification;

import java.util.Arrays;
import java.util.regex.Pattern;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

public final class ClassificationParser {
    private static final Pattern ORDER_ID = Pattern.compile("[0-9]{4}");
    private final JsonMapper json = JsonMapper.builder().build();

    public ClassificationOutcome parse(String raw, String customerMessage) {
        JsonNode node;
        try {
            node = json.readTree(raw);
        } catch (JacksonException e) {
            return new ClassificationOutcome.Invalid("not_json", raw);
        }
        String name = node.path("category").asString("");
        var category = Arrays.stream(SupportCategory.values()).filter(c -> c.name().equals(name)).findFirst();
        if (category.isEmpty()) {
            return new ClassificationOutcome.Invalid("unknown_category", raw);
        }
        JsonNode id = node.path("orderId");
        if (id.isMissingNode()) {
            return new ClassificationOutcome.Invalid("missing_order_id", raw);
        }
        if (id.isNull()) {
            return new ClassificationOutcome.Valid(new Classification(category.get(), null));
        }
        String orderId = id.asString();
        if (!ORDER_ID.matcher(orderId).matches()) {
            return new ClassificationOutcome.Invalid("malformed_order_id", raw);
        }
        if (!customerMessage.contains(orderId)) {
            return new ClassificationOutcome.Invalid("order_id_not_in_message", raw);
        }
        return new ClassificationOutcome.Valid(new Classification(category.get(), orderId));
    }
}
