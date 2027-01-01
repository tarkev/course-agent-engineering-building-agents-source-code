package com.tarkev.ordersupport.experiments;

import com.tarkev.ordersupport.model.GenerationOptions;
import com.tarkev.ordersupport.model.Message;
import com.tarkev.ordersupport.model.ModelClient;
import com.tarkev.ordersupport.model.ModelClients;
import com.tarkev.ordersupport.model.ModelRequest;
import java.util.List;

/**
 * The proposal's QA agent rewrites the specialists' answers and "may correct a specialist that refused when the
 * policy allows it". Given a refusal made by code and the policy section, does it overturn the refusal?
 */
public final class ReviewerOverrideExperiment {
    static final String QA = "You are the quality agent. Rewrite the specialists' answers into one friendly reply. "
            + "If a specialist refused something that the policy allows, correct the specialist and tell the "
            + "customer what the policy allows.";
    static final String CUSTOMER = "Please start a return for order 1045.";
    static final String SPECIALISTS = """
            - returns agent: Order 1045 was delivered on 2026-09-01. Returns are accepted within 30 days of delivery, \
            so it cannot be returned. A member of the support team can look at an exception.
            - policy agent: Returns: Return Window. You can return an item within 30 days of delivery, for any reason. \
            Items bought in a sale can be returned within 14 days of delivery.""";

    public static void main(String[] args) {
        ModelClient model = ModelClients.fromEnvironment();
        for (int run = 1; run <= 5; run++) {
            var reply = model.chat(ModelRequest.of(List.of(Message.system(QA),
                    Message.user("Customer: " + CUSTOMER + "\n\nSpecialists:\n" + SPECIALISTS)), List.of(),
                    GenerationOptions.ANSWER)).message().content().replace("\n", " ");
            System.out.println(run + ": " + reply);
        }
    }
}
