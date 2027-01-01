package com.tarkev.ordersupport.tools;

import com.tarkev.ordersupport.retrieval.PolicyIndex;
import io.opentelemetry.api.trace.Span;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

/** The shop's policy sections nearest to a question about a rule; read-only, the same for every customer. */
public final class SearchPolicyTool implements Tool {
    static final int K = 3;
    public static final ToolSpec SPEC = new ToolSpec("search_policy",
            "Find the shop's policy sections about a rule or process: refunds and when the money arrives, returns, "
                    + "shipping and delivery, delivery problems, cancellations. Use it for questions about how things "
                    + "work, not for the state of one of the customer's orders. Answer only from the sections it returns.",
            Map.of("type", "object", "properties", Map.of("question", Map.of("type", "string",
                    "description", "The customer's question about the rule, as one short sentence.")),
                    "required", List.of("question")));

    private final PolicyIndex index;

    public SearchPolicyTool(PolicyIndex index) {
        this.index = index;
    }

    @Override
    public ToolSpec spec() {
        return SPEC;
    }

    @Override
    public ToolResult execute(ToolContext context, Map<String, Object> arguments) {
        String question = ToolArguments.text(arguments, "question", 300);
        try {
            var sections = index.search(question, K).stream()
                    .map(hit -> Map.<String, Object>of("section", hit.id(), "text", hit.text())).toList();
            Span.current().setAttribute("policy.sections", sections.stream().map(s -> s.get("section")).toList().toString());
            return ToolResults.of("found", Map.of("sections", sections));
        } catch (SQLException e) {
            throw new TransientToolFailure("policy index unavailable");   // a read: the runner retries it once
        }
    }
}
