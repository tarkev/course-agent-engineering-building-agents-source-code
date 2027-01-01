package com.tarkev.ordersupport.evaluation;

import com.tarkev.ordersupport.classification.ModelClassifier;
import com.tarkev.ordersupport.classification.RuleBasedClassifier;
import com.tarkev.ordersupport.classification.SupportCategory;
import com.tarkev.ordersupport.model.ModelClients;
import com.tarkev.ordersupport.prompts.Prompt;
import io.opentelemetry.api.OpenTelemetry;
import java.util.ArrayList;
import java.util.List;

/**
 * The routing step on its own (15.01): for every suite message, the model's route with its time and tokens, and the
 * route the keyword rules would give. Where the suite labels a route, both are compared with the label.
 */
public final class RoutingSplit {
    public static void main(String[] args) throws Exception {
        var model = new ModelClassifier(ModelClients.fromEnvironment(), Prompt.load("classify-json", 1),
                OpenTelemetry.noop().getTracer("routing-split"));
        var rules = new RuleBasedClassifier();
        model.classify("Where is my order?");   // load the model before timing
        var millis = new ArrayList<Long>();
        int same = 0, labelled = 0, modelRight = 0, rulesRight = 0, rulesOther = 0;
        long tokens = 0;
        List<SuiteCase> cases = SuiteCases.load();
        for (SuiteCase c : cases) {
            long started = System.nanoTime();
            var byModel = model.classify(c.input());
            millis.add((System.nanoTime() - started) / 1_000_000);
            tokens += byModel.promptTokens() + byModel.outputTokens();
            SupportCategory byRules = rules.classify(c.input());
            String label = c.expect().route();
            if (byRules == SupportCategory.OTHER) {
                rulesOther++;
            }
            if (byModel.category() == byRules) {
                same++;
            } else {
                System.out.printf("  %-28s model %-16s rules %-16s label %s%n", c.id(), byModel.category(), byRules,
                        label == null ? "-" : label);
            }
            if (label != null) {
                labelled++;
                modelRight += byModel.category().name().equals(label) ? 1 : 0;
                rulesRight += byRules.name().equals(label) ? 1 : 0;
            }
        }
        millis.sort(null);
        System.out.printf("%d messages: model and rules agree on %d; rules say OTHER for %d%n", cases.size(), same,
                rulesOther);
        System.out.printf("labelled %d: model right %d, rules right %d%n", labelled, modelRight, rulesRight);
        System.out.printf("model routing: median %d ms, worst %d ms, %d tokens per message%n",
                millis.get(millis.size() / 2), millis.getLast(), tokens / cases.size());
    }
}
