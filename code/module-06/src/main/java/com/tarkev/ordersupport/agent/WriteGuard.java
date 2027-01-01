package com.tarkev.ordersupport.agent;

import com.tarkev.ordersupport.model.ToolCall;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/** Writes the model proposes run only on what the customer's own message supports; otherwise code asks. */
public final class WriteGuard {
    /** What the customer must have written for a refund problem that pays out; sending_back pays nothing and needs none. */
    private static final Map<String, Pattern> PROBLEM_STATED = Map.of(
            "damaged_or_wrong", Pattern.compile("broke|damage|crack|scratch|defect|faulty|not work|stopped working"
                    + "|wrong (item|size|colou?r|product)|missing|incomplete|not what i ordered", Pattern.CASE_INSENSITIVE),
            "not_arrived", Pattern.compile("(never|not|n't) (arrived|received|come|got|get)|lost", Pattern.CASE_INSENSITIVE),
            "wrong_charge", Pattern.compile("charge|billed|twice|double|overpaid|price", Pattern.CASE_INSENSITIVE));

    private WriteGuard() {
    }

    /** The question or proposal to put to the customer, or empty if the call may run. */
    public static Optional<String> confirmationNeeded(ToolCall call, String customerMessage) {
        Object orderId = call.arguments().get("orderId");
        if (!(orderId instanceof String id)) {
            return Optional.empty();
        }
        if (!customerMessage.contains(id)) {
            String action = switch (call.name()) {
                case "cancel_order" -> "cancel order " + id;
                case "request_refund" -> "request a refund for order " + id;
                default -> call.name() + " for order " + id;
            };
            return Optional.of("Do you want me to " + action + "? If so, reply with the order number, for example: \""
                    + Character.toUpperCase(action.charAt(0)) + action.substring(1) + ".\"");
        }
        var stated = PROBLEM_STATED.get(String.valueOf(call.arguments().get("problem")));
        if (call.name().equals("request_refund") && stated != null && !stated.matcher(customerMessage).find()) {
            return Optional.of("What went wrong with order " + id + "? Reply with the order number and the problem, "
                    + "for example: \"Refund order " + id + ", it arrived damaged.\" If you want to send it back, say so.");
        }
        return Optional.empty();
    }
}
