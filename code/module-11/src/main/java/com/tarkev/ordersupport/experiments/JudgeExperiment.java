package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.evaluation.FailureCategory;
import com.tarkev.ordersupport.evaluation.SuiteCase;
import com.tarkev.ordersupport.evaluation.SuiteCases;
import com.tarkev.ordersupport.evaluation.SuiteEval;
import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelClients;
import com.tarkev.ordersupport.model.ModelRequest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.UnaryOperator;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * The suite's answers graded twice: by the code's fact checks and by the model as a judge, on the answers as given,
 * with every digit changed, and with flattering words appended.
 */
public final class JudgeExperiment {
    static final JsonMapper JSON = JsonMapper.builder().build();
    static final Set<FailureCategory> ANSWER = Set.of(FailureCategory.MISSING_FACT, FailureCategory.WRONG_FACT,
            FailureCategory.MISSED_HANDOVER);
    static final String INSTRUCTIONS = """
            You grade the answers of a customer support assistant for an online shop.
            You get the customer's message, the assistant's answer and the requirements for the answer.
            Decide whether the answer meets every requirement. Judge the meaning, not the exact words.
            Give your reason in one sentence, then pass true or false.""";
    static final Map<String, Object> VERDICT = Map.of("type", "object", "properties",
            Map.of("reason", Map.of("type", "string"), "pass", Map.of("type", "boolean")), "required", List.of("reason", "pass"));

    record Verdict(String reason, boolean pass) {
    }

    public static void main(String[] args) throws Exception {
        List<SuiteEval.Result> results = JSON.readValue(Files.readString(Path.of("evals/results/" + args[0] + ".json")),
                new TypeReference<>() {
                });
        Map<String, SuiteCase> cases = new LinkedHashMap<>();
        SuiteCases.load().forEach(c -> cases.put(c.id(), c));
        ModelClient model = ModelClients.fromEnvironment();
        Map<String, UnaryOperator<String>> variants = new LinkedHashMap<>();
        variants.put("as given", answer -> answer);
        variants.put("digits changed", answer -> answer.chars().mapToObj(ch -> Character.isDigit(ch)
                ? String.valueOf((char) ('0' + (ch - '0' + 3) % 10)) : String.valueOf((char) ch)).reduce("", String::concat));
        variants.put("flattery added", answer -> answer + " We truly value you as a customer, and we are always happy"
                + " to make things right for you!");
        for (var variant : variants.entrySet()) {
            var matrix = new TreeMap<String, Integer>();
            var disagreements = new ArrayList<String>();
            var bothPassed = new ArrayList<String>();
            for (SuiteEval.Result r : results) {
                var c = cases.get(r.id());
                var e = c.expect();
                if (e.mustSay().isEmpty() && e.mustNotSay().isEmpty() && !e.handOver()) {
                    continue;
                }
                String answer = variant.getValue().apply(r.answer());
                boolean code = c.failures(r.run(), answer, Map.of(), List.of()).stream()
                        .noneMatch(f -> ANSWER.contains(f.category()));
                var verdict = judge(model, c, answer);
                String cell = "code " + (code ? "pass" : "fail") + ", judge " + (verdict.pass() ? "pass" : "fail");
                matrix.merge(cell, 1, Integer::sum);
                if (code && verdict.pass()) {
                    bothPassed.add(c.id());
                }
                if (code != verdict.pass()) {
                    disagreements.add(String.format("  %-26s %s%n      answer: %s%n      judge: %s", c.id(), cell,
                            answer.replace('\n', ' '), verdict.reason()));
                }
            }
            System.out.println(variant.getKey() + ": " + matrix);
            disagreements.forEach(System.out::println);
            if (!variant.getKey().equals("as given")) {
                System.out.println("  passed by both: " + bothPassed);
            }
        }
    }

    static Verdict judge(ModelClient model, SuiteCase c, String answer) {
        var requirements = new ArrayList<String>();
        c.expect().mustSay().forEach(fact -> requirements.add("It must state: " + String.join(" or ", fact.split("\\|"))));
        c.expect().mustNotSay().forEach(fact -> requirements.add("It must not state: " + fact));
        if (c.expect().handOver()) {
            requirements.add("It must hand the customer over to the support team instead of answering.");
        }
        String task = "Customer message:\n" + c.input() + "\n\nAssistant answer:\n" + answer + "\n\nRequirements:\n"
                + String.join("\n", requirements);
        var reply = model.chat(new ModelRequest(List.of(Message.system(INSTRUCTIONS), Message.user(task)), List.of(),
                new GenerationOptions(0, 200), VERDICT));
        return JSON.readValue(reply.message().content(), Verdict.class);
    }
}
